package org.brlog.fuzzyfind.connector;

import java.util.List;
import java.util.Optional;

import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.PackageInfo;

/**
 * Read-only view of one Integration Server. <b>Every operation is READ-ONLY</b>: implementations may only call
 * services listed in {@link ReadOnlyServiceAllowlist} (enforced with
 * {@link ReadOnlyServiceAllowlist#requireAllowed(String)}), must never create, change, delete, reload, enable,
 * disable or run user services, and must not follow redirects to other hosts or downgrade TLS.
 *
 * <p>Security: instances are bound to one {@link org.brlog.fuzzyfind.model.ServerProfile} and obtain the password only
 * through a {@link CredentialsProvider} per request (zeroing it afterwards). Messages in
 * {@link ConnectorException} are credential-scrubbed. Implementations must be safe to call from a background job; one
 * instance is used by at most one scan thread at a time.
 *
 * <p>Records returned by this interface carry the profile id of the connector's profile in their
 * {@link org.brlog.fuzzyfind.model.ArtifactId}.
 */
public interface IsConnector extends AutoCloseable {

	/** Cheap round trip that verifies host, TLS, credentials and the minimum permissions. Never throws for server-side problems: failures are reported in the status. */
	ConnectionStatus testConnection();

	/**
	 * All packages known to the server (enabled and disabled; filtering by exclusion is the scan's job).
	 *
	 * @throws ConnectorException on failure; kind AUTH aborts the whole scan
	 */
	List<PackageInfo> listPackages(CancellationToken cancel) throws ConnectorException;

	/**
	 * Direct children (folders and leaf nodes) of {@code namespace} inside {@code packageName}.
	 *
	 * @param namespace dotted folder namespace; empty string for the package root
	 * @return folder records have type {@code ArtifactType.FOLDER} and a qualified name equal to their dotted
	 *         namespace (used for traversal only; folders are not indexed); leaf records use {@code ns:name}. Never
	 *         null.
	 * @throws ConnectorException on failure; FORBIDDEN means "skip this node", AUTH/TLS/NETWORK abort
	 */
	List<ArtifactRecord> listChildren(String packageName, String namespace, CancellationToken cancel)
			throws ConnectorException;

	/**
	 * Like {@link #listChildren} but lets the caller choose the spelling sent as the folder parameter and returns a
	 * digest of the raw answer. Children are always resolved against {@code namespace} (the folder's own fully
	 * qualified dotted name without package prefix); {@code requestInterface} is only what goes on the wire. The
	 * default implementation ignores the spelling and has no digest.
	 */
	default NodeListing listNodes(String packageName, String requestInterface, String namespace,
			CancellationToken cancel) throws ConnectorException {
		return new NodeListing(listChildren(packageName, namespace, cancel), null);
	}

	/**
	 * FALLBACK: fully qualified names ({@code a.b:svc}) of the services of a package in one call (read-only
	 * {@code wm.server.packages:packageInfo}); only services, no folders and no other node types.
	 *
	 * @throws ConnectorException UNSUPPORTED by default
	 */
	default List<String> listPackageServices(String packageName, CancellationToken cancel) throws ConnectorException {
		throw new ConnectorException(ConnectorException.ErrorKind.UNSUPPORTED,
				"Listing a whole package is not supported by this connector");
	}

	/**
	 * Optional detail lookup for one node (e.g. description, last modified, signature info) used to enrich a record.
	 *
	 * @return empty when the node does not exist or the server does not expose more metadata
	 */
	Optional<ArtifactRecord> getNodeMetadata(String packageName, String qualifiedName, CancellationToken cancel)
			throws ConnectorException;

	/** Releases HTTP resources; does not throw. */
	@Override
	void close();
}
