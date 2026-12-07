package org.brlog.fuzzyfind.connector;

import org.brlog.fuzzyfind.model.ServerProfile;

/**
 * Supplies the password for a profile on demand. The password is never stored in {@link ServerProfile}, the index,
 * preferences or logs; production implementations read Eclipse secure storage
 * ({@code org.eclipse.equinox.security}) or prompt the user.
 *
 * <p>Contract: the returned array belongs to the caller, who must overwrite it with zeros
 * ({@code java.util.Arrays.fill(pw, '\0')}) as soon as the request has been authenticated. Implementations return a
 * fresh copy each call.
 */
@FunctionalInterface
public interface CredentialsProvider {
	/**
	 * @return the password, or null if none is stored (the connector then fails with
	 *         {@link ConnectorException.ErrorKind#AUTH})
	 * @throws ConnectorException with kind AUTH if the user cancelled a prompt or storage is locked
	 */
	char[] getPassword(ServerProfile profile) throws ConnectorException;
}
