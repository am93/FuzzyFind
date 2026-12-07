package org.brlog.fuzzyfind.tests.support;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import org.brlog.fuzzyfind.index.ArtifactIndex;
import org.brlog.fuzzyfind.index.IndexGeneration;
import org.brlog.fuzzyfind.index.IndexSnapshot;
import org.brlog.fuzzyfind.index.IndexStore;
import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.ScanReport;

/** Test double for {@link IndexStore} (the real implementation is owned by another module). Not for main code. */
public final class InMemoryIndexStore implements IndexStore {
	private static final class Gen {
		final long number;
		final Map<ArtifactId, ArtifactRecord> records = new TreeMap<>();
		final Map<String, PackageInfo> packages = new LinkedHashMap<>();
		ScanReport report;

		Gen(long number) {
			this.number = number;
		}
	}

	private final String profileId;
	private Gen current;
	private boolean writerOpen;
	public int commits;
	public int aborts;

	public InMemoryIndexStore(String profileId) {
		this.profileId = profileId;
	}

	@Override
	public String profileId() {
		return profileId;
	}

	@Override
	public synchronized Optional<IndexSnapshot> openCurrent() {
		return current == null ? Optional.empty() : Optional.of(new Snap(current));
	}

	@Override
	public synchronized IndexGeneration beginGeneration() {
		if (writerOpen) {
			throw new IllegalStateException("a generation is already open");
		}
		writerOpen = true;
		return new Writer(new Gen((current == null ? 0 : current.number) + 1));
	}

	@Override
	public synchronized void deleteAll() {
		current = null;
	}

	public synchronized long currentGeneration() {
		return current == null ? 0 : current.number;
	}

	private final class Writer implements IndexGeneration {
		private final Gen gen;
		private boolean ended;

		Writer(Gen gen) {
			this.gen = gen;
		}

		@Override
		public long number() {
			return gen.number;
		}

		@Override
		public void addPackage(PackageInfo info) {
			gen.packages.put(info.name(), info);
		}

		@Override
		public void addArtifacts(Collection<ArtifactRecord> records) {
			for (ArtifactRecord r : records) {
				if (!r.id().profileId().equals(profileId)) {
					throw new IllegalArgumentException("foreign profile record " + r.id());
				}
				gen.records.putIfAbsent(r.id(), r); // first written wins, like FileIndexStore
			}
		}

		@Override
		public IndexSnapshot commit(ScanReport report) throws IOException {
			synchronized (InMemoryIndexStore.this) {
				if (ended) {
					throw new IOException("generation already ended");
				}
				ended = true;
				gen.report = report;
				current = gen;
				writerOpen = false;
				commits++;
				return new Snap(gen);
			}
		}

		@Override
		public void abort() {
			synchronized (InMemoryIndexStore.this) {
				if (!ended) {
					ended = true;
					writerOpen = false;
					aborts++;
				}
			}
		}

		@Override
		public void close() {
			abort();
		}
	}

	private final class Snap implements IndexSnapshot {
		private final Gen gen;

		Snap(Gen gen) {
			this.gen = gen;
		}

		@Override
		public long generation() {
			return gen.number;
		}

		@Override
		public int schemaVersion() {
			return IndexStore.CURRENT_VERSION;
		}

		@Override
		public Instant createdAt() {
			return Instant.EPOCH;
		}

		@Override
		public Optional<ScanReport> report() {
			return Optional.ofNullable(gen.report);
		}

		@Override
		public ArtifactIndex artifacts() {
			return new ArtifactIndex() {
				@Override
				public Iterator<ArtifactRecord> iterator() {
					return gen.records.values().iterator();
				}

				@Override
				public String profileId() {
					return profileId;
				}

				@Override
				public int size() {
					return gen.records.size();
				}

				@Override
				public Optional<ArtifactRecord> get(ArtifactId id) {
					return Optional.ofNullable(gen.records.get(id));
				}

				@Override
				public List<PackageInfo> packages() {
					return Collections.unmodifiableList(new ArrayList<>(gen.packages.values()));
				}
			};
		}

		@Override
		public void close() {
			// nothing to release
		}
	}
}
