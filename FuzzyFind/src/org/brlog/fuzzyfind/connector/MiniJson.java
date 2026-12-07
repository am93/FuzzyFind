package org.brlog.fuzzyfind.connector;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal, dependency free JSON reader (RFC 8259 subset: everything except that numbers become {@link Long} or
 * {@link Double}). Objects become {@code LinkedHashMap<String,Object>}, arrays {@code ArrayList<Object>}, strings
 * {@link String}, booleans {@link Boolean}, null stays {@code null}. Nesting depth is bounded so hostile input cannot
 * overflow the stack. Throws {@link IllegalArgumentException} (never a credential bearing message) on malformed input.
 */
public final class MiniJson {
	/** Maximum nesting depth of arrays/objects. */
	public static final int MAX_DEPTH = 64;

	private final String s;
	private int pos;

	private MiniJson(String s) {
		this.s = s;
	}

	/** @throws IllegalArgumentException when {@code text} is not one complete JSON value */
	public static Object parse(String text) {
		if (text == null) {
			throw new IllegalArgumentException("no JSON text");
		}
		MiniJson p = new MiniJson(text);
		if (!text.isEmpty() && text.charAt(0) == '﻿') {
			p.pos = 1;
		}
		p.skipWs();
		Object v = p.value(0);
		p.skipWs();
		if (p.pos != text.length()) {
			throw p.error("trailing characters");
		}
		return v;
	}

	private IllegalArgumentException error(String what) {
		return new IllegalArgumentException("Malformed JSON at offset " + pos + ": " + what);
	}

	private void skipWs() {
		while (pos < s.length()) {
			char c = s.charAt(pos);
			if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
				pos++;
			} else {
				break;
			}
		}
	}

	private Object value(int depth) {
		if (depth > MAX_DEPTH) {
			throw error("nesting too deep");
		}
		if (pos >= s.length()) {
			throw error("unexpected end");
		}
		char c = s.charAt(pos);
		switch (c) {
		case '{':
			return object(depth);
		case '[':
			return array(depth);
		case '"':
			return string();
		case 't':
			return literal("true", Boolean.TRUE);
		case 'f':
			return literal("false", Boolean.FALSE);
		case 'n':
			return literal("null", null);
		default:
			if (c == '-' || (c >= '0' && c <= '9')) {
				return number();
			}
			throw error("unexpected character");
		}
	}

	private Object literal(String word, Object result) {
		if (!s.startsWith(word, pos)) {
			throw error("bad literal");
		}
		pos += word.length();
		return result;
	}

	private Map<String, Object> object(int depth) {
		Map<String, Object> m = new LinkedHashMap<>();
		pos++; // {
		skipWs();
		if (peek() == '}') {
			pos++;
			return m;
		}
		while (true) {
			skipWs();
			if (peek() != '"') {
				throw error("object key expected");
			}
			String key = string();
			skipWs();
			if (peek() != ':') {
				throw error("':' expected");
			}
			pos++;
			skipWs();
			m.put(key, value(depth + 1));
			skipWs();
			char c = peek();
			pos++;
			if (c == '}') {
				return m;
			}
			if (c != ',') {
				throw error("',' or '}' expected");
			}
		}
	}

	private List<Object> array(int depth) {
		List<Object> l = new ArrayList<>();
		pos++; // [
		skipWs();
		if (peek() == ']') {
			pos++;
			return l;
		}
		while (true) {
			skipWs();
			l.add(value(depth + 1));
			skipWs();
			char c = peek();
			pos++;
			if (c == ']') {
				return l;
			}
			if (c != ',') {
				throw error("',' or ']' expected");
			}
		}
	}

	private char peek() {
		if (pos >= s.length()) {
			throw error("unexpected end");
		}
		return s.charAt(pos);
	}

	private String string() {
		pos++; // opening quote
		StringBuilder sb = new StringBuilder();
		while (true) {
			if (pos >= s.length()) {
				throw error("unterminated string");
			}
			char c = s.charAt(pos++);
			if (c == '"') {
				return sb.toString();
			}
			if (c < 0x20) {
				throw error("control character in string");
			}
			if (c != '\\') {
				sb.append(c);
				continue;
			}
			if (pos >= s.length()) {
				throw error("unterminated escape");
			}
			char e = s.charAt(pos++);
			switch (e) {
			case '"':
			case '\\':
			case '/':
				sb.append(e);
				break;
			case 'b':
				sb.append('\b');
				break;
			case 'f':
				sb.append('\f');
				break;
			case 'n':
				sb.append('\n');
				break;
			case 'r':
				sb.append('\r');
				break;
			case 't':
				sb.append('\t');
				break;
			case 'u':
				if (pos + 4 > s.length()) {
					throw error("bad unicode escape");
				}
				try {
					sb.append((char) Integer.parseInt(s.substring(pos, pos + 4), 16));
				} catch (NumberFormatException ex) {
					throw error("bad unicode escape");
				}
				pos += 4;
				break;
			default:
				throw error("bad escape");
			}
		}
	}

	private Object number() {
		int start = pos;
		if (s.charAt(pos) == '-') {
			pos++;
		}
		boolean integral = true;
		while (pos < s.length()) {
			char c = s.charAt(pos);
			if (c >= '0' && c <= '9') {
				pos++;
			} else if (c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') {
				integral = false;
				pos++;
			} else {
				break;
			}
		}
		String t = s.substring(start, pos);
		try {
			if (integral) {
				try {
					return Long.valueOf(t);
				} catch (NumberFormatException overflow) {
					return Double.valueOf(t);
				}
			}
			return Double.valueOf(t);
		} catch (NumberFormatException ex) {
			throw error("bad number");
		}
	}
}
