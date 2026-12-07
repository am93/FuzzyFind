package org.brlog.fuzzyfind.connector;

import java.util.Objects;

/** A scheduled user task as reported by the server. Not a namespace node; attributed to a package by its service. */
public final class ScheduledTask {
	private final String oid;
	private final String service;
	private final String type;
	private final String description;
	private final String state;

	public ScheduledTask(String oid, String service, String type, String description, String state) {
		this.oid = Objects.requireNonNull(oid, "oid");
		this.service = service == null ? "" : service;
		this.type = type == null ? "" : type;
		this.description = description == null ? "" : description;
		this.state = state == null ? "" : state;
	}

	public String oid() {
		return oid;
	}

	/** Qualified service name ({@code ns:name}); empty if the server did not say. */
	public String service() {
		return service;
	}

	public String type() {
		return type;
	}

	public String description() {
		return description;
	}

	public String state() {
		return state;
	}
}
