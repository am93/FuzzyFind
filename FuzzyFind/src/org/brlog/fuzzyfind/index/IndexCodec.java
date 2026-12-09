package org.brlog.fuzzyfind.index;

import java.io.Closeable;
import java.io.EOFException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.NodeTypeMapping;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.PackageScanResult;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;

/**
 * Binary codec of one generation file ({@code index.dat}); the format is documented in {@code docs/INDEX-FORMAT.md}.
 * Streaming on both sides: records are written as they arrive and parsed in a single pass, the CRC-32 trailer is
 * verified after the parse (a corrupt file is discarded as a whole).
 */
final class IndexCodec {

	static final byte[] MAGIC = { 'F', 'F', 'I', 'D', 'X', 0x0D, 0x0A, 0x1A };
	static final String FILE_NAME = "index.dat";
	/** Magic (8) + schema version (4). */
	static final int PREFIX_LENGTH = 12;

	private static final int TAG_PACKAGE = 1;
	private static final int TAG_RECORD = 2;
	private static final int TAG_END = 3;
	private static final int TRAILER = 8;

	private IndexCodec() {
	}

	/** The file is torn, truncated, has a bad checksum or is otherwise not a valid generation. */
	static final class CorruptIndexException extends IOException {
		private static final long serialVersionUID = 1L;

		CorruptIndexException(String message) {
			super(message);
		}
	}

	/** Fully parsed generation file. */
	static final class Loaded {
		int version;
		long generation;
		Instant createdAt;
		String profileId;
		ArtifactRecord[] records;
		List<PackageInfo> packages;
		ScanReport report;
	}

	// ---------------------------------------------------------------- writing

	static final class Writer implements Closeable {
		private final FileOutputStream fos;
		private final byte[] buf = new byte[1 << 16];
		private int pos;
		private final CRC32 crc = new CRC32();
		private final Map<String, Integer> dict = new HashMap<>();
		private long records;
		private boolean finished;

		Writer(Path file, int version, long generation, String profileId, Instant createdAt) throws IOException {
			OwnerOnly.createFile(file);
			this.fos = new FileOutputStream(file.toFile());
			boolean ok = false;
			try {
				raw(MAGIC, 0, MAGIC.length);
				int32(version);
				int64(generation);
				int64(createdAt.toEpochMilli());
				str(profileId);
				ok = true;
			} finally {
				if (!ok) {
					fos.close();
				}
			}
		}

		void writePackage(PackageInfo p) throws IOException {
			u8(TAG_PACKAGE);
			str(p.name());
			str(p.description());
			u8(p.enabled() ? 1 : 0);
			optStr(p.version());
			optLong(p.lastModified());
		}

		void writeRecord(ArtifactRecord r) throws IOException {
			u8(TAG_RECORD);
			ArtifactId id = r.id();
			dict(id.packageName());
			str(id.qualifiedName());
			String def = defaultName(id.qualifiedName());
			if (r.name().equals(def)) {
				u8(0);
			} else {
				u8(1);
				str(r.name());
			}
			dict(r.namespace());
			dict(r.type().id());
			str(r.description());
			if (r.displayName().equals(r.name())) {
				u8(0);
			} else {
				u8(1);
				str(r.displayName());
			}
			dict(r.parentFolder());
			optLong(r.lastModified());
			varint(r.extra().size());
			for (Map.Entry<String, String> e : r.extra().entrySet()) {
				dict(e.getKey());
				str(e.getValue());
			}
			records++;
		}

		/** Writes the footer and trailer, fsyncs and closes. */
		void finish(ScanReport report, int packageCount) throws IOException {
			u8(TAG_END);
			varint(records);
			varint(packageCount);
			if (report == null) {
				u8(0);
			} else {
				u8(1);
				writeReport(report);
			}
			flushBuf();
			long c = crc.getValue();
			byte[] t = new byte[TRAILER];
			for (int i = 0; i < TRAILER; i++) {
				t[i] = (byte) (c >>> (56 - 8 * i));
			}
			fos.write(t);
			fos.getFD().sync();
			finished = true;
			fos.close();
		}

		@Override
		public void close() throws IOException {
			if (!finished) {
				fos.close();
			}
		}

		private void writeReport(ScanReport r) throws IOException {
			str(r.profileId());
			str(r.status().name());
			instant(r.startedAt());
			instant(r.endedAt());
			varint(r.packageResults().size());
			for (PackageScanResult p : r.packageResults()) {
				str(p.packageName());
				str(p.status().name());
				varint(p.artifactCount());
				varint(p.durationMillis());
				str(p.message());
			}
			strList(r.skippedPackages());
			strList(r.errors());
			if (!r.serverFingerprint().isEmpty() || !r.excludedPackages().isEmpty()) {
				// optional trailing fields; absent in reports written before they existed. The excluded list is only
				// written when non-empty, so indexes without exclusions stay byte-compatible with older builds.
				str(r.serverFingerprint());
			}
			if (!r.excludedPackages().isEmpty()) {
				strList(r.excludedPackages());
			}
		}

		private void instant(Instant i) throws IOException {
			zigzag(i.getEpochSecond());
			varint(i.getNano());
		}

		private void strList(List<String> l) throws IOException {
			varint(l.size());
			for (String s : l) {
				str(s);
			}
		}

		private void dict(String s) throws IOException {
			Integer idx = dict.get(s);
			if (idx != null) {
				varint(idx + 1L);
			} else {
				dict.put(s, dict.size());
				varint(0);
				str(s);
			}
		}

		private void optStr(String s) throws IOException {
			if (s == null) {
				u8(0);
			} else {
				u8(1);
				str(s);
			}
		}

		private void optLong(Long v) throws IOException {
			if (v == null) {
				u8(0);
			} else {
				u8(1);
				zigzag(v);
			}
		}

		private void str(String s) throws IOException {
			byte[] b = s.getBytes(StandardCharsets.UTF_8);
			varint(b.length);
			raw(b, 0, b.length);
		}

		private void zigzag(long v) throws IOException {
			varint((v << 1) ^ (v >> 63));
		}

		private void varint(long v) throws IOException {
			while ((v & ~0x7FL) != 0) {
				u8((int) ((v & 0x7F) | 0x80));
				v >>>= 7;
			}
			u8((int) v);
		}

		private void int32(int v) throws IOException {
			for (int i = 24; i >= 0; i -= 8) {
				u8(v >>> i);
			}
		}

		private void int64(long v) throws IOException {
			for (int i = 56; i >= 0; i -= 8) {
				u8((int) (v >>> i));
			}
		}

		private void u8(int b) throws IOException {
			if (pos == buf.length) {
				flushBuf();
			}
			buf[pos++] = (byte) b;
		}

		private void raw(byte[] b, int off, int len) throws IOException {
			while (len > 0) {
				if (pos == buf.length) {
					flushBuf();
				}
				int n = Math.min(len, buf.length - pos);
				System.arraycopy(b, off, buf, pos, n);
				pos += n;
				off += n;
				len -= n;
			}
		}

		private void flushBuf() throws IOException {
			if (pos > 0) {
				crc.update(buf, 0, pos);
				fos.write(buf, 0, pos);
				pos = 0;
			}
		}
	}

	static String defaultName(String qualifiedName) {
		int i = qualifiedName.lastIndexOf(':');
		return i >= 0 ? qualifiedName.substring(i + 1) : qualifiedName;
	}

	// ---------------------------------------------------------------- reading

	/** Reads only magic + schema version. */
	static int peekVersion(Path file) throws IOException {
		try (InputStream in = Files.newInputStream(file)) {
			byte[] h = in.readNBytes(PREFIX_LENGTH);
			if (h.length < PREFIX_LENGTH) {
				throw new CorruptIndexException("file too short");
			}
			for (int i = 0; i < MAGIC.length; i++) {
				if (h[i] != MAGIC[i]) {
					throw new CorruptIndexException("bad magic");
				}
			}
			return ((h[8] & 0xFF) << 24) | ((h[9] & 0xFF) << 16) | ((h[10] & 0xFF) << 8) | (h[11] & 0xFF);
		}
	}

	/**
	 * Parses and verifies a file written with {@code expectedVersion}.
	 *
	 * @throws CorruptIndexException on any structural problem or checksum mismatch
	 */
	static Loaded read(Path file, int expectedVersion) throws IOException {
		long size = Files.size(file);
		if (size < PREFIX_LENGTH + TRAILER) {
			throw new CorruptIndexException("file too short");
		}
		try (InputStream is = Files.newInputStream(file)) {
			In in = new In(is, size - TRAILER);
			return parse(in, is, expectedVersion);
		} catch (EOFException | IndexOutOfBoundsException | NegativeArraySizeException e) {
			throw new CorruptIndexException("truncated or malformed: " + e.getClass().getSimpleName());
		} catch (IllegalArgumentException | NullPointerException e) {
			throw new CorruptIndexException("malformed content: " + e.getMessage());
		}
	}

	private static Loaded parse(In in, InputStream rawIn, int expectedVersion) throws IOException {
		byte[] magic = new byte[MAGIC.length];
		for (int i = 0; i < magic.length; i++) {
			magic[i] = (byte) in.u8();
		}
		if (!Arrays.equals(magic, MAGIC)) {
			throw new CorruptIndexException("bad magic");
		}
		Loaded l = new Loaded();
		l.version = in.int32();
		if (l.version != expectedVersion) {
			throw new CorruptIndexException("unexpected schema version " + l.version);
		}
		l.generation = in.int64();
		l.createdAt = Instant.ofEpochMilli(in.int64());
		l.profileId = in.str();
		List<String> dict = new ArrayList<>();
		Map<String, ArtifactType> types = new HashMap<>();
		List<ArtifactRecord> recs = new ArrayList<>();
		List<PackageInfo> pkgs = new ArrayList<>();
		long declaredRecords = -1;
		int declaredPackages = -1;
		boolean ended = false;
		while (!ended) {
			int tag = in.u8();
			switch (tag) {
			case TAG_PACKAGE: {
				String name = in.str();
				String desc = in.str();
				boolean enabled = in.u8() != 0;
				String version = in.u8() != 0 ? in.str() : null;
				Long lm = in.u8() != 0 ? Long.valueOf(in.zigzag()) : null;
				pkgs.add(new PackageInfo(name, desc, enabled, version, lm));
				break;
			}
			case TAG_RECORD:
				recs.add(readRecord(in, dict, types, l.profileId));
				break;
			case TAG_END:
				declaredRecords = in.varint();
				declaredPackages = (int) in.varint();
				l.report = in.u8() != 0 ? readReport(in) : null;
				ended = true;
				break;
			default:
				throw new CorruptIndexException("unknown tag " + tag);
			}
		}
		if (in.remaining() != 0) {
			throw new CorruptIndexException("trailing bytes");
		}
		byte[] t = rawIn.readNBytes(TRAILER + 1);
		if (t.length != TRAILER) {
			throw new CorruptIndexException("bad trailer length");
		}
		long stored = 0;
		for (int i = 0; i < TRAILER; i++) {
			stored = (stored << 8) | (t[i] & 0xFF);
		}
		if (stored != in.crc.getValue()) {
			throw new CorruptIndexException("checksum mismatch");
		}
		if (declaredRecords != recs.size() || declaredPackages != pkgs.size()) {
			throw new CorruptIndexException("count mismatch");
		}
		l.records = sortAndDedupe(recs);
		l.packages = pkgs;
		return l;
	}

	/** Natural order; for duplicate ids the FIRST written record wins (fresh records are written before carried ones). */
	private static ArtifactRecord[] sortAndDedupe(List<ArtifactRecord> recs) {
		ArtifactRecord[] a = recs.toArray(new ArtifactRecord[0]);
		Arrays.sort(a);
		int n = 0;
		for (int i = 0; i < a.length; i++) {
			if (n > 0 && a[n - 1].id().equals(a[i].id())) {
				continue; // sort is stable: the earlier written duplicate is already kept
			}
			a[n++] = a[i];
		}
		return n == a.length ? a : Arrays.copyOf(a, n);
	}

	private static ArtifactRecord readRecord(In in, List<String> dict, Map<String, ArtifactType> types, String profileId)
			throws IOException {
		String pkg = in.dict(dict);
		String qn = in.str();
		String name = in.u8() == 0 ? defaultName(qn) : in.str();
		String ns = in.dict(dict);
		String typeId = in.dict(dict);
		ArtifactType type = types.get(typeId);
		if (type == null) {
			type = ArtifactType.of(typeId);
			types.put(typeId, type);
		}
		String desc = in.str();
		String display = in.u8() == 0 ? name : in.str();
		String parent = in.dict(dict);
		Long lm = in.u8() != 0 ? Long.valueOf(in.zigzag()) : null;
		ArtifactRecord.Builder b = ArtifactRecord.builder(new ArtifactId(profileId, pkg, qn), name).namespace(ns)
				.type(type).description(desc).displayName(display).parentFolder(parent).lastModified(lm);
		long extras = in.varint();
		Map<String, String> raw = null;
		for (long i = 0; i < extras; i++) {
			String k = in.dict(dict);
			String v = in.str();
			b.extra(k, v);
			if (k.equals("rawType") || k.equals("rawSubType") || k.equals("svcSubType") || k.equals("nodeSubType")) {
				if (raw == null) {
					raw = new HashMap<>(4);
				}
				raw.put(k, v);
			}
		}
		if (raw != null && !type.equals(ArtifactType.FOLDER) && !type.equals(ArtifactType.SCHEDULE)) {
			// Re-derive from the stored raw server values: indexes written by an older build carry coarse or Unknown
			// types, the mapping table has improved since (no rescan needed when the raw values were stored).
			String key = raw.get("rawType") + "\u0000" + raw.get("rawSubType") + "\u0000" + raw.get("svcSubType")
					+ "\u0000" + raw.get("nodeSubType");
			ArtifactType derived = types.get(key);
			if (derived == null) {
				derived = NodeTypeMapping.map(raw.get("rawType"), raw.get("nodeSubType"), raw.get("rawSubType"),
						raw.get("svcSubType"));
				types.put(key, derived);
			}
			if (!derived.equals(type) && !derived.equals(ArtifactType.UNKNOWN)) {
				b.type(derived);
			}
		}
		return b.build();
	}

	private static ScanReport readReport(In in) throws IOException {
		String profile = in.str();
		ScanStatus status = ScanStatus.valueOf(in.str());
		Instant started = in.instant();
		Instant ended = in.instant();
		int n = (int) in.varint();
		List<PackageScanResult> results = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			String name = in.str();
			ScanStatus st = ScanStatus.valueOf(in.str());
			int count = (int) in.varint();
			long dur = in.varint();
			String msg = in.str();
			results.add(new PackageScanResult(name, st, count, dur, msg));
		}
		List<String> skipped = in.strList();
		List<String> errors = in.strList();
		String fingerprint = in.remaining() > 0 ? in.str() : "";
		List<String> excluded = in.remaining() > 0 ? in.strList() : List.of();
		return new ScanReport(profile, status, started, ended, results, skipped, errors, fingerprint, excluded);
	}

	private static final class In {
		private final InputStream is;
		private final byte[] buf = new byte[1 << 16];
		private int pos;
		private int lim;
		private long left;
		final CRC32 crc = new CRC32();

		In(InputStream is, long payloadLength) {
			this.is = is;
			this.left = payloadLength;
		}

		long remaining() {
			return left + (lim - pos);
		}

		int u8() throws IOException {
			if (pos == lim) {
				fill();
			}
			return buf[pos++] & 0xFF;
		}

		private void fill() throws IOException {
			if (left <= 0) {
				throw new EOFException();
			}
			int n = is.read(buf, 0, (int) Math.min(buf.length, left));
			if (n <= 0) {
				throw new EOFException();
			}
			crc.update(buf, 0, n);
			left -= n;
			pos = 0;
			lim = n;
		}

		int int32() throws IOException {
			int v = 0;
			for (int i = 0; i < 4; i++) {
				v = (v << 8) | u8();
			}
			return v;
		}

		long int64() throws IOException {
			long v = 0;
			for (int i = 0; i < 8; i++) {
				v = (v << 8) | u8();
			}
			return v;
		}

		long varint() throws IOException {
			long v = 0;
			for (int shift = 0; shift < 64; shift += 7) {
				int b = u8();
				v |= (long) (b & 0x7F) << shift;
				if ((b & 0x80) == 0) {
					return v;
				}
			}
			throw new CorruptIndexException("varint too long");
		}

		long zigzag() throws IOException {
			long v = varint();
			return (v >>> 1) ^ -(v & 1);
		}

		Instant instant() throws IOException {
			long s = zigzag();
			long n = varint();
			return Instant.ofEpochSecond(s, n);
		}

		String str() throws IOException {
			long len = varint();
			if (len < 0 || len > remaining()) {
				throw new CorruptIndexException("string length out of range");
			}
			if (len == 0) {
				return "";
			}
			byte[] b = new byte[(int) len];
			int off = 0;
			while (off < b.length) {
				if (pos == lim) {
					fill();
				}
				int n = Math.min(b.length - off, lim - pos);
				System.arraycopy(buf, pos, b, off, n);
				pos += n;
				off += n;
			}
			return new String(b, StandardCharsets.UTF_8);
		}

		String dict(List<String> dict) throws IOException {
			long n = varint();
			if (n == 0) {
				String s = str();
				dict.add(s);
				return s;
			}
			if (n > dict.size()) {
				throw new CorruptIndexException("bad dictionary reference");
			}
			return dict.get((int) n - 1);
		}

		List<String> strList() throws IOException {
			int n = (int) varint();
			List<String> l = new ArrayList<>();
			for (int i = 0; i < n; i++) {
				l.add(str());
			}
			return l;
		}
	}
}
