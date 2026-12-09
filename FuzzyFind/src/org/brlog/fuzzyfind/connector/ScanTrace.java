package org.brlog.fuzzyfind.connector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * In-memory, bounded diagnostic trace of the requests of ONE scan: service, parameters (package / interface names
 * only, never credentials), HTTP status, body size, elapsed time and, for the first few distinct request shapes and
 * for suspicious answers, a short scrubbed sample of the body. Exists so that a user can send the real server answers
 * of a failing scan. Response bodies carry metadata only; they still go through {@link CredentialScrubber} and any
 * occurrence of the word "authorization" is removed.
 *
 * <p>Thread-safe. Total size is bounded by {@link #MAX_CHARS}; further entries are counted but not kept.
 */
public final class ScanTrace {
	public static final int MAX_CHARS = 200 * 1024;
	public static final int MAX_SAMPLE = 600;
	/** Distinct (service, parameter-name-set) shapes whose first answer is always sampled. */
	public static final int MAX_SHAPE_SAMPLES = 6;
	/** Samples kept for answers that produced zero items / a protocol error (on top of the shape samples). */
	public static final int MAX_SUSPECT_SAMPLES = 15;

	private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}\\p{Cf}\\u2028\\u2029]");
	private static final Pattern AUTHORIZATION = Pattern.compile("(?i)authori[sz]ation");

	/** One request; the sample may be attached later by {@link ScanTrace#sample}. */
	public static final class Entry {
		private final int seq;
		private String line;
		private String sample;
		private String survey;

		Entry(int seq, String line, String sample) {
			this.seq = seq;
			this.line = line;
			this.sample = sample;
		}
	}

	private final List<Entry> entries = new ArrayList<>();
	private final Set<String> shapes = new HashSet<>();
	private int shapeSamples;
	private int suspectSamples;
	private int seq;
	private int dropped;
	private int chars;
	private boolean surveyDone;
	private final TypeSurvey resolved = new TypeSurvey();

	/** Records a request; returns the entry so a sample can be attached once the outcome is known. */
	public synchronized Entry record(String service, Map<String, String> params, int httpStatus, int bodyBytes,
			long elapsedMillis, String note, String bodyText) {
		StringBuilder sb = new StringBuilder();
		sb.append('#').append(++seq).append(" GET ").append(service);
		Map<String, String> sorted = new TreeMap<>(params);
		char sep = '?';
		for (Map.Entry<String, String> e : sorted.entrySet()) {
			sb.append(sep).append(e.getKey()).append('=').append(clean(e.getValue(), 300));
			sep = '&';
		}
		sb.append(" -> HTTP ").append(httpStatus <= 0 ? "none" : Integer.toString(httpStatus)).append(", ")
				.append(bodyBytes).append(" B, ").append(elapsedMillis).append(" ms");
		if (note != null && !note.isEmpty()) {
			sb.append(", ").append(clean(note, 300));
		}
		String shape = service + "|" + sorted.keySet();
		String sample = null;
		if (bodyText != null && shapes.add(shape) && shapeSamples < MAX_SHAPE_SAMPLES) {
			shapeSamples++;
			sample = sampleOf(bodyText);
		}
		Entry e = new Entry(seq, sb.toString(), sample);
		int cost = e.line.length() + (sample == null ? 0 : sample.length()) + 16;
		if (chars + cost > MAX_CHARS) {
			dropped++;
			return e; // not kept
		}
		chars += cost;
		entries.add(e);
		return e;
	}

	/** Appends a note (e.g. mapped item count) to an entry's line. */
	public synchronized void annotate(Entry e, String note) {
		if (e != null && note != null && !note.isEmpty()) {
			e.line = e.line + ", " + clean(note, 300);
		}
	}

	/** Attaches a sample to an entry that has none yet (zero items, protocol error); bounded count. */
	public synchronized void sample(Entry e, String bodyText) {
		if (e == null || e.sample != null || bodyText == null || suspectSamples >= MAX_SUSPECT_SAMPLES
				|| !entries.contains(e)) {
			return;
		}
		String s = sampleOf(bodyText);
		if (chars + s.length() + 16 > MAX_CHARS) {
			return;
		}
		suspectSamples++;
		chars += s.length() + 16;
		e.sample = s;
	}

	/**
	 * Attaches the type survey ({@link TypeSurvey#render()}) of the FIRST listing that contained items, once per
	 * trace; kept even when the size limit is reached (bounded to 4000 characters).
	 */
	public synchronized void typeSurvey(Entry e, TypeSurvey survey) {
		if (e == null || survey == null || surveyDone || !survey.hasItems()) {
			return;
		}
		surveyDone = true;
		StringBuilder sb = new StringBuilder();
		for (String l : survey.render().split("\n")) {
			sb.append(clean(l, 600)).append('\n');
		}
		String t = sb.toString();
		e.survey = t.length() > 4000 ? t.substring(0, 4000) + "...[truncated]\n" : t;
	}

	/** Adds the type values seen in a {@code getNode} answer to the survey of resolved (extra lookup) types. */
	public synchronized void resolvedSurvey(TypeSurvey survey) {
		if (survey != null) {
			resolved.merge(survey);
		}
	}

	public synchronized int size() {
		return entries.size() + dropped;
	}

	/** Plain text for the clipboard. */
	public synchronized String render() {
		StringBuilder sb = new StringBuilder();
		sb.append("FuzzyFind scan trace (").append(entries.size() + dropped).append(" request(s))\n");
		sb.append("NOTE: contains short, best-effort redacted samples of server responses (names, types, counts); ")
				.append("review before sharing.\n");
		for (Entry e : entries) {
			sb.append(e.line).append('\n');
			if (e.survey != null) {
				for (String l : e.survey.split("\n")) {
					sb.append("    ").append(l).append('\n');
				}
			}
			if (e.sample != null) {
				sb.append("    body: ").append(e.sample).append('\n');
			}
		}
		if (resolved.hasItems()) {
			sb.append("types resolved with getNode (extra lookups):\n");
			for (String l : resolved.render().split("\n")) {
				sb.append("    ").append(clean(l, 600)).append('\n');
			}
		}
		if (dropped > 0) {
			sb.append("... ").append(dropped).append(" more request(s) not recorded (trace size limit)\n");
		}
		return sb.toString();
	}

	static String sampleOf(String body) {
		String s = clean(body, MAX_SAMPLE + 40);
		s = CredentialScrubber.scrubSample(s);
		if (s.length() > MAX_SAMPLE) {
			s = s.substring(0, MAX_SAMPLE) + "...[truncated]";
		}
		return s;
	}

	/** Scrubs credentials, removes the word "authorization", collapses line breaks and bounds the length. */
	static String clean(String text, int max) {
		if (text == null) {
			return "";
		}
		String s = text.length() > max * 4 ? text.substring(0, max * 4) : text;
		s = CredentialScrubber.scrub(s);
		s = AUTHORIZATION.matcher(s).replaceAll("[removed]");
		s = CONTROL.matcher(s).replaceAll(" ");
		return s.length() > max ? s.substring(0, max) : s;
	}

	@Override
	public String toString() {
		return "ScanTrace[" + size() + " requests]";
	}
}
