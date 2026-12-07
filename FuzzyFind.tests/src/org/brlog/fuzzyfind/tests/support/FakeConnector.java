package org.brlog.fuzzyfind.tests.support;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.connector.ConnectionStatus;
import org.brlog.fuzzyfind.connector.ConnectorException;
import org.brlog.fuzzyfind.connector.IsConnector;
import org.brlog.fuzzyfind.connector.IsEnrichmentSource;
import org.brlog.fuzzyfind.connector.ScheduledTask;
import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.PackageInfo;

/** Scriptable in-memory connector for discovery tests. */
public final class FakeConnector implements IsConnector, IsEnrichmentSource {
	public final String profileId;
	public List<PackageInfo> packages = new ArrayList<>();
	public ConnectorException listPackagesError;
	private final Map<String, List<ArtifactRecord>> children = new HashMap<>();
	private final Map<String, ConnectorException> childErrors = new HashMap<>();
	public Map<String, Map<String, String>> triggers = new HashMap<>();
	public List<ScheduledTask> tasks = new ArrayList<>();
	public ConnectorException triggersError;
	public ConnectorException tasksError;
	public ConnectorException connectionsError;
	public BiConsumer<String, String> onList = (p, ns) -> {
	};
	public final List<String> calls = new ArrayList<>();

	public FakeConnector(String profileId) {
		this.profileId = profileId;
	}

	public FakeConnector pkg(String name) {
		packages.add(new PackageInfo(name, "", true, null, null));
		return this;
	}

	public FakeConnector disabledPkg(String name) {
		packages.add(new PackageInfo(name, "", false, null, null));
		return this;
	}

	public static String key(String pkg, String ns) {
		return pkg + "|" + ns;
	}

	public ArtifactRecord rec(String pkg, String qualified, ArtifactType type) {
		boolean folder = type.equals(ArtifactType.FOLDER);
		int c = qualified.indexOf(':');
		String name = folder ? qualified.substring(qualified.lastIndexOf('.') + 1) : qualified.substring(c + 1);
		return ArtifactRecord.builder(new ArtifactId(profileId, pkg, qualified), name).type(type).build();
	}

	public FakeConnector child(String pkg, String ns, String qualified, ArtifactType type) {
		children.computeIfAbsent(key(pkg, ns), k -> new ArrayList<>()).add(rec(pkg, qualified, type));
		return this;
	}

	public FakeConnector child(String pkg, String ns, ArtifactRecord r) {
		children.computeIfAbsent(key(pkg, ns), k -> new ArrayList<>()).add(r);
		return this;
	}

	public FakeConnector fail(String pkg, String ns, ConnectorException e) {
		childErrors.put(key(pkg, ns), e);
		return this;
	}

	@Override
	public ConnectionStatus testConnection() {
		return ConnectionStatus.ok("fake", 0);
	}

	@Override
	public List<PackageInfo> listPackages(CancellationToken cancel) throws ConnectorException {
		if (listPackagesError != null) {
			throw listPackagesError;
		}
		return new ArrayList<>(packages);
	}

	@Override
	public List<ArtifactRecord> listChildren(String packageName, String namespace, CancellationToken cancel)
			throws ConnectorException {
		calls.add(key(packageName, namespace));
		onList.accept(packageName, namespace);
		ConnectorException e = childErrors.get(key(packageName, namespace));
		if (e != null) {
			throw e;
		}
		return new ArrayList<>(children.getOrDefault(key(packageName, namespace), Collections.emptyList()));
	}

	@Override
	public Optional<ArtifactRecord> getNodeMetadata(String packageName, String qualifiedName, CancellationToken cancel) {
		return Optional.empty();
	}

	@Override
	public void close() {
		// nothing
	}

	@Override
	public Map<String, Map<String, String>> triggerDetails(CancellationToken cancel) throws ConnectorException {
		if (triggersError != null) {
			throw triggersError;
		}
		return triggers;
	}

	@Override
	public List<ScheduledTask> scheduledTasks(CancellationToken cancel) throws ConnectorException {
		if (tasksError != null) {
			throw tasksError;
		}
		return tasks;
	}

	@Override
	public Map<String, Map<String, String>> adapterConnectionDetails(CancellationToken cancel)
			throws ConnectorException {
		if (connectionsError != null) {
			throw connectionsError;
		}
		return Collections.emptyMap();
	}
}
