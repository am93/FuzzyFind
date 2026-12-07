package org.brlog.fuzzyfind.model;

import java.util.List;
import java.util.Optional;

/**
 * Persistence of {@link ServerProfile}s (non-secret data only; passwords live in secure storage and are reached via
 * {@link org.brlog.fuzzyfind.connector.CredentialsProvider}). Implemented by the storage/UI module.
 */
public interface ProfileRepository {
	/** All profiles ordered by name. Never null. */
	List<ServerProfile> list();

	Optional<ServerProfile> find(String profileId);

	/** Inserts or replaces the profile with the same id. */
	void save(ServerProfile profile);

	/** Removes the profile; the caller is responsible for dropping its index and stored password. */
	void delete(String profileId);
}
