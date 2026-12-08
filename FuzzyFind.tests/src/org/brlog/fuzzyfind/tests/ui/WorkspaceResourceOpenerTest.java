package org.brlog.fuzzyfind.tests.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.ui.open.WorkspacePaths;
import org.brlog.fuzzyfind.ui.open.WorkspaceResourceOpener;
import org.brlog.fuzzyfind.ui.open.WorkspaceResourceOpener.Kind;
import org.junit.jupiter.api.Test;

class WorkspaceResourceOpenerTest {
	private static ArtifactRecord rec(String pkg, String qn) {
		return ArtifactRecord.builder(new ArtifactId("p", pkg, qn), "x").build();
	}

	/** Fake workspace: key "project/seg/seg" to kind. */
	private static final class Fake implements WorkspaceResourceOpener.WorkspaceAccess {
		final Map<String, Kind> res = new HashMap<>();
		final List<String> projects = new ArrayList<>();
		final List<String> calls = new ArrayList<>();
		boolean failOpen;

		void add(String project, String path, Kind k) {
			if (!projects.contains(project)) {
				projects.add(project);
			}
			res.put(project + "/" + path, k);
		}

		@Override
		public List<String> projectNames() {
			return projects;
		}

		@Override
		public Kind kind(String project, List<String> path) {
			return res.getOrDefault(project + "/" + String.join("/", path), Kind.NONE);
		}

		@Override
		public void openFile(String project, List<String> path) throws Exception {
			if (failOpen) {
				throw new IllegalStateException("no editor");
			}
			calls.add("open:" + project + "/" + String.join("/", path));
		}

		@Override
		public void reveal(String project, List<String> path) {
			calls.add("reveal:" + project + "/" + String.join("/", path));
		}
	}

	@Test
	void elementFoldersFollowNamespaceAndName() {
		assertEquals(List.of("ns", "sub", "name"), WorkspacePaths.elementFolders("ns.sub:name"));
		assertEquals(List.of("name"), WorkspacePaths.elementFolders("name"));
		assertEquals(List.of("a", "b"), WorkspacePaths.elementFolders("a:b"));
		assertTrue(WorkspacePaths.elementFolders("ns:").isEmpty());
		assertTrue(WorkspacePaths.elementFolders(null).isEmpty());
		assertTrue(WorkspacePaths.elementFolders("..:x").isEmpty());
		assertTrue(WorkspacePaths.elementFolders("a:b/c").isEmpty());
	}

	@Test
	void candidatesPreferFilesThenFolderAndProjectNamedAfterPackage() {
		List<WorkspacePaths.Candidate> c = WorkspacePaths.candidates("Pkg", "ns.sub:name");
		assertEquals(6, c.size());
		assertEquals("Pkg:ns/sub/name/node.ndf", c.get(0).toString());
		assertEquals("*:Pkg/ns/sub/name/node.ndf", c.get(1).toString());
		assertEquals("Pkg:ns/sub/name/flow.xml", c.get(2).toString());
		assertEquals("Pkg:ns/sub/name/", c.get(4).toString());
		assertFalse(c.get(5).isFile());
		assertTrue(WorkspacePaths.candidates("../x", "a:b").isEmpty());
		assertTrue(WorkspacePaths.candidates(null, "a:b").isEmpty());
	}

	@Test
	void opensExistingFileWithPreferenceOrder() {
		Fake f = new Fake();
		f.add("Pkg", "ns/sub/name/flow.xml", Kind.FILE);
		f.add("Pkg", "ns/sub/name", Kind.FOLDER);
		WorkspaceResourceOpener o = new WorkspaceResourceOpener(f);
		assertTrue(o.canOpen(rec("Pkg", "ns.sub:name")));
		assertTrue(o.open(rec("Pkg", "ns.sub:name")).isOpened());
		assertEquals(List.of("open:Pkg/ns/sub/name/flow.xml"), f.calls);
		f.add("Pkg", "ns/sub/name/node.ndf", Kind.FILE);
		o.open(rec("Pkg", "ns.sub:name"));
		assertEquals("open:Pkg/ns/sub/name/node.ndf", f.calls.get(1));
	}

	@Test
	void findsPackageFolderInsideAnyProject() {
		Fake f = new Fake();
		f.add("Other", "x/y", Kind.FOLDER);
		f.add("Main", "Pkg/ns/sub/name", Kind.FOLDER);
		WorkspaceResourceOpener o = new WorkspaceResourceOpener(f);
		assertTrue(o.open(rec("Pkg", "ns.sub:name")).isOpened());
		assertEquals(List.of("reveal:Main/Pkg/ns/sub/name"), f.calls);
	}

	@Test
	void noResourceMeansCannotOpenAndUnsupported() {
		Fake f = new Fake();
		f.add("Pkg", "ns/sub/other/node.ndf", Kind.FILE);
		f.add("Pkg", "ns/sub/name", Kind.FILE); // wrong kind for a folder candidate
		WorkspaceResourceOpener o = new WorkspaceResourceOpener(f);
		assertFalse(o.canOpen(rec("Pkg", "ns.sub:name")));
		assertNull(o.find(rec("Pkg", "ns.sub:name")));
		assertFalse(o.open(rec("Pkg", "ns.sub:name")).isOpened());
		assertTrue(o.open(rec("Pkg", "ns.sub:name")).message().contains("unverified"));
	}

	@Test
	void editorFailureIsContained() {
		Fake f = new Fake();
		f.add("Pkg", "ns/sub/name/node.ndf", Kind.FILE);
		f.failOpen = true;
		var r = new WorkspaceResourceOpener(f).open(rec("Pkg", "ns.sub:name"));
		assertFalse(r.isOpened());
		assertTrue(r.message().contains("Pkg/ns/sub/name/node.ndf") && r.message().contains("no editor"));
	}
}
