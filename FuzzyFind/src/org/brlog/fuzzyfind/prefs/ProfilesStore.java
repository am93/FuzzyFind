package org.brlog.fuzzyfind.prefs;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import org.brlog.fuzzyfind.model.ProfileRepository;
import org.brlog.fuzzyfind.model.ServerProfile;

/**
 * {@link ProfileRepository} persisting non-secret profile fields through a {@link ProfileStorage}. Thread-safe; every
 * mutation is written through immediately (the storage flushes) and listeners are notified afterwards.
 */
public final class ProfilesStore implements ProfileRepository {
	private final ProfileStorage storage;
	private final List<ServerProfile> profiles = new ArrayList<>();
	private String lastSelectedId;
	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	private boolean loaded;

	public ProfilesStore(ProfileStorage storage) {
		this.storage = Objects.requireNonNull(storage, "storage");
	}

	private synchronized void ensureLoaded() {
		if (!loaded) {
			ProfileCodec.Decoded d = ProfileCodec.decode(storage.read());
			profiles.clear();
			profiles.addAll(d.profiles);
			lastSelectedId = d.lastSelectedId;
			loaded = true;
		}
	}

	@Override
	public synchronized List<ServerProfile> list() {
		ensureLoaded();
		List<ServerProfile> l = new ArrayList<>(profiles);
		l.sort(Comparator.comparing((ServerProfile p) -> p.name().toLowerCase()).thenComparing(ServerProfile::id));
		return l;
	}

	@Override
	public synchronized Optional<ServerProfile> find(String profileId) {
		ensureLoaded();
		for (ServerProfile p : profiles) {
			if (p.id().equals(profileId)) {
				return Optional.of(p);
			}
		}
		return Optional.empty();
	}

	/**
	 * Persist-first: the new state is written to storage before the in-memory state changes, so a failing storage
	 * leaves memory and disk consistent (the old state) and the caller gets the exception.
	 *
	 * @throws IllegalStateException if the profiles could not be persisted
	 */
	@Override
	public void save(ServerProfile profile) {
		Objects.requireNonNull(profile, "profile");
		synchronized (this) {
			ensureLoaded();
			List<ServerProfile> next = new ArrayList<>(profiles);
			boolean replaced = false;
			for (int i = 0; i < next.size(); i++) {
				if (next.get(i).id().equals(profile.id())) {
					next.set(i, profile);
					replaced = true;
					break;
				}
			}
			if (!replaced) {
				next.add(profile);
			}
			persist(next, lastSelectedId);
			profiles.clear();
			profiles.addAll(next);
		}
		fire();
	}

	/** @throws IllegalStateException if the profiles could not be persisted (nothing is removed then) */
	@Override
	public void delete(String profileId) {
		synchronized (this) {
			ensureLoaded();
			List<ServerProfile> next = new ArrayList<>(profiles);
			if (!next.removeIf(p -> p.id().equals(profileId))) {
				return;
			}
			String nextSelected = profileId.equals(lastSelectedId) ? null : lastSelectedId;
			persist(next, nextSelected);
			profiles.clear();
			profiles.addAll(next);
			lastSelectedId = nextSelected;
		}
		fire();
	}

	/** Id of the profile last selected in the view, if it still exists. */
	public synchronized Optional<String> lastSelectedId() {
		ensureLoaded();
		if (lastSelectedId != null && find(lastSelectedId).isPresent()) {
			return Optional.of(lastSelectedId);
		}
		return Optional.empty();
	}

	/** @throws IllegalStateException if it could not be persisted (the remembered selection is then unchanged) */
	public synchronized void setLastSelectedId(String id) {
		ensureLoaded();
		if (Objects.equals(id, lastSelectedId)) {
			return;
		}
		persist(profiles, id);
		lastSelectedId = id;
	}

	/** Listener is called (on the mutating thread) after save/delete. */
	public void addChangeListener(Runnable r) {
		listeners.add(r);
	}

	public void removeChangeListener(Runnable r) {
		listeners.remove(r);
	}

	private void fire() {
		for (Runnable r : listeners) {
			try {
				r.run();
			} catch (RuntimeException e) {
				// a faulty listener must not break persistence
			}
		}
	}

	private void persist(List<ServerProfile> toWrite, String selectedId) {
		try {
			storage.write(ProfileCodec.encode(toWrite, selectedId));
		} catch (IOException e) {
			throw new IllegalStateException("Could not save server profiles: " + e.getMessage(), e); //$NON-NLS-1$
		}
	}
}
