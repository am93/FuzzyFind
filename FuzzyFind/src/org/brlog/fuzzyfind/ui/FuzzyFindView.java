package org.brlog.fuzzyfind.ui;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.brlog.fuzzyfind.Activator;
import org.brlog.fuzzyfind.FuzzyFindServices;
import org.brlog.fuzzyfind.exclusion.PackageExclusions;
import org.brlog.fuzzyfind.index.ArtifactIndex;
import org.brlog.fuzzyfind.index.IndexSnapshot;
import org.brlog.fuzzyfind.index.IndexStore;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;
import org.brlog.fuzzyfind.model.ServerProfile;
import org.brlog.fuzzyfind.prefs.ExclusionSettings;
import org.brlog.fuzzyfind.prefs.GeneralSettings;
import org.brlog.fuzzyfind.scan.ScanAlreadyRunningException;
import org.brlog.fuzzyfind.scan.ScanListener;
import org.brlog.fuzzyfind.scan.ScanProgress;
import org.brlog.fuzzyfind.scan.ScanService;
import org.brlog.fuzzyfind.search.ScoredArtifact;
import org.brlog.fuzzyfind.search.SearchEngine;
import org.brlog.fuzzyfind.search.SearchQuery;
import org.brlog.fuzzyfind.search.SearchResult;
import org.brlog.fuzzyfind.ui.model.ArtifactFormat;
import org.brlog.fuzzyfind.ui.model.Debouncer;
import org.brlog.fuzzyfind.ui.model.FilterOptions;
import org.brlog.fuzzyfind.ui.model.ItemFilter;
import org.brlog.fuzzyfind.ui.model.PackageExclusionFilter;
import org.brlog.fuzzyfind.ui.model.IconKeys;
import org.brlog.fuzzyfind.ui.model.QuerySequencer;
import org.brlog.fuzzyfind.ui.model.ResultColumn;
import org.brlog.fuzzyfind.ui.model.ResultOrdering;
import org.brlog.fuzzyfind.ui.model.StatusTextComposer;
import org.brlog.fuzzyfind.ui.model.StatusTextComposer.Connection;
import org.brlog.fuzzyfind.ui.open.ArtifactOpener;
import org.brlog.fuzzyfind.ui.open.OpenFeedback;
import org.brlog.fuzzyfind.ui.open.OpenResult;
import org.brlog.fuzzyfind.ui.probe.ProbeCollector;
import org.brlog.fuzzyfind.ui.probe.ProbeReport;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IMenuManager;
import org.eclipse.jface.action.IToolBarManager;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.action.Separator;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.jface.viewers.ColumnViewerToolTipSupport;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.jface.viewers.TableViewerColumn;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CLabel;
import org.eclipse.swt.custom.StackLayout;
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.events.KeyAdapter;
import org.eclipse.swt.events.KeyEvent;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.ProgressBar;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.ISharedImages;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.dialogs.PreferencesUtil;
import org.eclipse.ui.part.ViewPart;

/**
 * FuzzyFind search view. Layout: server row, search row with filters, inline message, results table (virtual) or an
 * empty-state hint, status line. Everything searches the LOCAL cache; the network is only used by Test connection and
 * Rescan. This class is compiled and reviewed but has NOT been run in a live workbench.
 */
public class FuzzyFindView extends ViewPart {
	public static final String ID = "org.brlog.fuzzyfind.ui.FuzzyFindView"; //$NON-NLS-1$
	static final String PAGE_GENERAL = "org.brlog.fuzzyfind.ui.preferences"; //$NON-NLS-1$
	static final String PAGE_SERVERS = "org.brlog.fuzzyfind.ui.servers"; //$NON-NLS-1$

	private final FuzzyFindServices services = FuzzyFindServices.get();
	private final QuerySequencer sequencer = new QuerySequencer();
	private final ResultOrdering ordering = new ResultOrdering();
	private final List<ResultLabelProvider> labelProviders = new ArrayList<>();
	private final List<TableColumn> columns = new ArrayList<>();

	private Display display;
	private volatile boolean disposed;
	private Debouncer debouncer;
	private Clipboard clipboard;

	// widgets
	private Combo profileCombo;
	private Button testButton;
	private Text search;
	private Combo typeCombo;
	private Combo packageCombo;
	private Combo namespaceCombo;
	private CLabel messageLabel;
	private Composite stack;
	private StackLayout stackLayout;
	private CLabel hint;
	private TableViewer viewer;
	private CLabel statusLabel;
	private ProgressBar progressBar;
	private Action scanAction;
	private Action copyReportAction;

	// state (UI thread only unless noted)
	private List<ServerProfile> profiles = new ArrayList<>();
	private ServerProfile selectedProfile;
	private IndexSnapshot snapshot;
	private ArtifactIndex index;
	private FilterOptions options = FilterOptions.empty();
	/** Exclusion rules (global regexes + profile list) the shown options/results were computed with. */
	private PackageExclusions exclusions = PackageExclusions.none();
	private List<ScoredArtifact> relevance = List.of();
	private ScanReport shownReport;
	private Connection connection = Connection.NO_SERVER;
	private boolean scanning;
	private String progressText = ""; //$NON-NLS-1$
	private int loadSeq;
	private boolean indexLoading;
	/** Results as currently displayed in the table (same order/indices as the table rows). */
	private List<ScoredArtifact> shownItems = List.of();
	/** False until createPartControl has built every widget; listeners fired by programmatic setText are ignored. */
	private boolean initialized;
	/** True while filter combos are repopulated programmatically (SWT.Modify fires on setText/removeAll). */
	private boolean updatingFilters;
	private int testSeq;

	private final Runnable profilesListener = () -> {
		if (!disposed) {
			display.asyncExec(() -> {
				if (!disposed) {
					refreshProfiles();
				}
			});
		}
	};

	private final ScanListener scanListener = new ScanListener() {
		@Override
		public void scanStarted(String profileId) {
			post(profileId, () -> {
				scanning = true;
				progressText = "Scanning..."; //$NON-NLS-1$
				updateScanUi();
			});
		}

		@Override
		public void scanProgress(ScanProgress p) {
			post(p.profileId(), () -> {
				progressText = StatusTextComposer.progress(p);
				if (!progressBar.isDisposed()) {
					progressBar.setMaximum(Math.max(1, p.packagesTotal()));
					progressBar.setSelection(Math.min(p.packagesDone(), Math.max(1, p.packagesTotal())));
				}
				updateStatus();
			});
		}

		@Override
		public void scanFinished(ScanReport report) {
			post(report.profileId(), () -> {
				scanning = false;
				progressText = ""; //$NON-NLS-1$
				shownReport = report;
				updateScanUi();
				switch (report.status()) {
				case FAILED:
					showMessage(IStatus.ERROR, "Scan failed (" + StatusTextComposer.problemLines(report).size() //$NON-NLS-1$
								+ " problems). " + firstError(report) //$NON-NLS-1$
								+ " Hover the status line or use View menu > Copy scan report."); //$NON-NLS-1$
					break;
				case PARTIAL:
					showMessage(IStatus.WARNING, "Scan finished with problems: " //$NON-NLS-1$
							+ StatusTextComposer.scanStatusText(report) + ". Hover the status line for details or use View menu > Copy scan report."); //$NON-NLS-1$
					break;
				case CANCELLED:
					showMessage(IStatus.INFO, "Scan cancelled; the previous index is unchanged."); //$NON-NLS-1$
					break;
				default:
					showMessage(IStatus.OK, ""); //$NON-NLS-1$
					break;
				}
				reloadIndex(false);
			});
		}

		private void post(String profileId, Runnable r) {
			if (disposed || display.isDisposed()) {
				return;
			}
			display.asyncExec(() -> {
				if (!disposed && selectedProfile != null && selectedProfile.id().equals(profileId)) {
					r.run();
				}
			});
		}
	};

	private final FuzzyFindServices.CacheListener cacheListener = new FuzzyFindServices.CacheListener() {
		@Override
		public void cacheClearing(String profileId) {
			// release the in-memory snapshot BEFORE files are deleted (runs on the clearing thread)
			if (disposed || display.isDisposed()) {
				return;
			}
			display.syncExec(() -> {
				if (!disposed && (profileId == null || selectedProfile != null && selectedProfile.id().equals(profileId))) {
					dropIndex();
				}
			});
		}

		@Override
		public void cacheChanged(String profileId) {
			if (disposed || display.isDisposed()) {
				return;
			}
			display.asyncExec(() -> {
				if (!disposed && (profileId == null || selectedProfile != null && selectedProfile.id().equals(profileId))) {
					reloadIndex(false);
				}
			});
		}

		@Override
		public void cacheCleared(String profileId) {
			if (disposed || display.isDisposed()) {
				return;
			}
			display.asyncExec(() -> {
				if (!disposed && (profileId == null || selectedProfile != null && selectedProfile.id().equals(profileId))) {
					shownReport = null;
					reloadIndex(true);
				}
			});
		}
	};

	private final IEclipsePreferences.IPreferenceChangeListener prefListener = e -> {
		// the node also holds profiles.document and the last selected profile: only react to view settings
		if (!GeneralSettings.affectsView(e.getKey())) {
			return;
		}
		final boolean exclusionsChanged = e.getKey() == null
				|| GeneralSettings.EXCLUDED_PACKAGE_PATTERNS.equals(e.getKey());
		if (!disposed && !display.isDisposed()) {
			display.asyncExec(() -> {
				if (!disposed) {
					applySettings();
					if (exclusionsChanged) {
						reloadIndex(false); // recomputes counts and filter lists, then searches again
					} else {
						runSearchNow();
					}
				}
			});
		}
	};

	// ------------------------------------------------------------------------------------------------ creation

	@Override
	public void createPartControl(Composite parent) {
		display = parent.getDisplay();
		clipboard = new Clipboard(display);
		// created before any widget so that modify listeners can never see a null debouncer
		debouncer = new Debouncer((task, ms) -> {
			Runnable r = () -> {
				if (!disposed) {
					task.run();
				}
			};
			display.timerExec((int) ms, r);
			return () -> display.timerExec(-1, r);
		}, GeneralSettings.load().debounceMs(), this::runSearchNow);
		GridLayout gl = new GridLayout(1, false);
		gl.marginWidth = 4;
		gl.marginHeight = 4;
		parent.setLayout(gl);

		createServerRow(parent);
		createSearchRow(parent);

		messageLabel = new CLabel(parent, SWT.NONE);
		GridData mgd = new GridData(SWT.FILL, SWT.CENTER, true, false);
		mgd.exclude = true;
		messageLabel.setLayoutData(mgd);
		messageLabel.setVisible(false);

		stack = new Composite(parent, SWT.NONE);
		stack.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
		stackLayout = new StackLayout();
		stack.setLayout(stackLayout);
		createTable(stack);
		hint = new CLabel(stack, SWT.CENTER);

		createStatusRow(parent);
		createActions();

		parent.addDisposeListener(e -> dispose0());
		services.profiles().addChangeListener(profilesListener);
		InstanceScope.INSTANCE.getNode(Activator.PLUGIN_ID).addPreferenceChangeListener(prefListener);
		services.scanService().ifPresent(s -> s.addListener(scanListener));
		services.addCacheListener(cacheListener);
		initialized = true;

		applySettings();
		refreshProfiles();
	}

	private void createServerRow(Composite parent) {
		Composite row = new Composite(parent, SWT.NONE);
		GridLayout l = new GridLayout(4, false);
		l.marginWidth = 0;
		l.marginHeight = 0;
		row.setLayout(l);
		row.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		new Label(row, SWT.NONE).setText("Server:"); //$NON-NLS-1$
		profileCombo = new Combo(row, SWT.READ_ONLY | SWT.DROP_DOWN);
		profileCombo.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		profileCombo.addListener(SWT.Selection, e -> onProfileSelected(profileCombo.getSelectionIndex()));
		testButton = new Button(row, SWT.PUSH);
		testButton.setText("Test connection"); //$NON-NLS-1$
		testButton.setToolTipText("Checks host, TLS and credentials with a read-only request. Search itself works offline."); //$NON-NLS-1$
		testButton.addListener(SWT.Selection, e -> testConnection());
		Button manage = new Button(row, SWT.PUSH);
		manage.setText("Manage profiles..."); //$NON-NLS-1$
		manage.addListener(SWT.Selection, e -> openPreferences(PAGE_SERVERS));
	}

	private void createSearchRow(Composite parent) {
		Composite row = new Composite(parent, SWT.NONE);
		GridLayout l = new GridLayout(4, false);
		l.marginWidth = 0;
		l.marginHeight = 0;
		row.setLayout(l);
		row.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

		search = new Text(row, SWT.SEARCH | SWT.ICON_CANCEL | SWT.ICON_SEARCH | SWT.BORDER);
		search.setMessage("Search name, package, namespace, description (fuzzy)"); //$NON-NLS-1$
		GridData sg = new GridData(SWT.FILL, SWT.CENTER, true, false);
		sg.minimumWidth = 160;
		search.setLayoutData(sg);
		search.addModifyListener(e -> {
			if (!initialized) {
				return;
			}
			ordering.resetToRelevance();
			updateSortIndicator();
			debouncer.trigger();
		});
		search.addListener(SWT.DefaultSelection, e -> {
			if (e.detail == SWT.ICON_CANCEL) {
				search.setText(""); //$NON-NLS-1$
			} else {
				debouncer.flush();
			}
		});
		search.addKeyListener(new KeyAdapter() {
			@Override
			public void keyPressed(KeyEvent e) {
				if (e.keyCode == SWT.ARROW_DOWN) {
					focusTable();
					e.doit = false;
				} else if (e.keyCode == SWT.ESC) {
					search.setText(""); //$NON-NLS-1$
				}
			}
		});

		typeCombo = new Combo(row, SWT.READ_ONLY | SWT.DROP_DOWN);
		typeCombo.setToolTipText("Filter by artifact type"); //$NON-NLS-1$
		typeCombo.addListener(SWT.Selection, e -> {
			typeFilterTouched = true;
			runSearchNow();
		});
		packageCombo = new Combo(row, SWT.READ_ONLY | SWT.DROP_DOWN);
		packageCombo.setToolTipText("Filter by package"); //$NON-NLS-1$
		packageCombo.addListener(SWT.Selection, e -> runSearchNow());
		namespaceCombo = new Combo(row, SWT.DROP_DOWN);
		namespaceCombo.setToolTipText("Namespace prefix, for example my.ns (type or pick a top-level namespace)"); //$NON-NLS-1$
		namespaceCombo.addModifyListener(e -> {
			if (initialized && !updatingFilters) {
				debouncer.trigger();
			}
		});
		namespaceCombo.addListener(SWT.Selection, e -> runSearchNow());
		resetFilterCombos(FilterOptions.empty(), "", ""); //$NON-NLS-1$ //$NON-NLS-2$
	}

	private void createTable(Composite parent) {
		viewer = new TableViewer(parent, SWT.VIRTUAL | SWT.FULL_SELECTION | SWT.MULTI | SWT.BORDER);
		Table table = viewer.getTable();
		table.setHeaderVisible(true);
		table.setLinesVisible(false);
		viewer.setContentProvider(new ResultsContent());
		ColumnViewerToolTipSupport.enableFor(viewer);
		for (ResultColumn rc : ResultColumn.values()) {
			TableViewerColumn vc = new TableViewerColumn(viewer, SWT.NONE);
			vc.getColumn().setText(rc.title());
			vc.getColumn().setWidth(rc.defaultWidth());
			vc.getColumn().setMoveable(true);
			vc.getColumn().setResizable(true);
			ResultLabelProvider lp = new ResultLabelProvider(rc, true);
			labelProviders.add(lp);
			columns.add(vc.getColumn());
			vc.setLabelProvider(lp);
			vc.getColumn().addListener(SWT.Selection, e -> {
				ordering.toggle(rc);
				updateSortIndicator();
				applyOrdering();
			});
		}
		viewer.addOpenListener(e -> openSelected());
		table.addKeyListener(new KeyAdapter() {
			@Override
			public void keyPressed(KeyEvent e) {
				boolean mod = (e.stateMask & SWT.MOD1) != 0;
				if (mod && (e.keyCode == 'c' || e.keyCode == 'C')) {
					if ((e.stateMask & SWT.SHIFT) != 0) {
						copyPath();
					} else {
						copyQualifiedName();
					}
					e.doit = false;
				} else if (e.keyCode == SWT.ARROW_UP && table.getSelectionIndex() <= 0) {
					search.setFocus();
				}
			}
		});
		MenuManager mm = new MenuManager();
		mm.setRemoveAllWhenShown(true);
		mm.addMenuListener(this::fillContextMenu);
		Menu menu = mm.createContextMenu(table);
		table.setMenu(menu);
	}

	private void createStatusRow(Composite parent) {
		Composite row = new Composite(parent, SWT.NONE);
		GridLayout l = new GridLayout(2, false);
		l.marginWidth = 0;
		l.marginHeight = 0;
		row.setLayout(l);
		row.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		statusLabel = new CLabel(row, SWT.NONE);
		statusLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		progressBar = new ProgressBar(row, SWT.SMOOTH | SWT.HORIZONTAL);
		GridData pg = new GridData(SWT.END, SWT.CENTER, false, false);
		pg.widthHint = 140;
		pg.exclude = true;
		progressBar.setLayoutData(pg);
		progressBar.setVisible(false);
	}

	private void createActions() {
		ISharedImages si = PlatformUI.getWorkbench().getSharedImages();
		scanAction = new Action("Rescan") { //$NON-NLS-1$
			@Override
			public void run() {
				toggleScan();
			}
		};
		scanAction.setImageDescriptor(si.getImageDescriptor(ISharedImages.IMG_ELCL_SYNCED));
		scanAction.setToolTipText("Rescan the selected server into a new index (read-only)"); //$NON-NLS-1$
		IToolBarManager tb = getViewSite().getActionBars().getToolBarManager();
		tb.add(scanAction);

		IMenuManager vm = getViewSite().getActionBars().getMenuManager();
		vm.add(new Action("Preferences...") { //$NON-NLS-1$
			@Override
			public void run() {
				openPreferences(PAGE_GENERAL);
			}
		});
		vm.add(new Separator());
		copyReportAction = new Action("Copy scan report") { //$NON-NLS-1$
			@Override
			public void run() {
				copyScanReport();
			}
		};
		copyReportAction.setToolTipText("Copies the full report of the last scan (status, counts, errors, times) to the clipboard"); //$NON-NLS-1$
		copyReportAction.setEnabled(false);
		vm.add(copyReportAction);
		Action copyTraceAction = new Action("Copy scan trace") { //$NON-NLS-1$
			@Override
			public void run() {
				copyScanTrace();
			}
		};
		copyTraceAction.setToolTipText("Copies the request trace of the last scan (services called, HTTP status, sizes, short response samples; no credentials) to the clipboard"); //$NON-NLS-1$
		vm.add(copyTraceAction);
		Action probeAction = new Action(OpenFeedback.REPORT_ACTION_NAME) {
			@Override
			public void run() {
				copyDesignerReport();
			}
		};
		probeAction.setToolTipText("Copies facts about this workbench (bundles, views, editors, commands, workspace layout; no credentials) to the clipboard. Run it inside webMethods Designer and send the text to the plug-in author."); //$NON-NLS-1$
		vm.add(probeAction);
		vm.add(new Action("Clear cache...") { //$NON-NLS-1$
			@Override
			public void run() {
				clearCache();
			}
		});
		getViewSite().getActionBars().updateActionBars();
	}

	private void fillContextMenu(IMenuManager m) {
		List<ScoredArtifact> sel = selection();
		boolean one = sel.size() == 1;
		ArtifactOpener op = services.openers();
		Action open = new Action("Open in Designer") { //$NON-NLS-1$
			@Override
			public void run() {
				openSelected();
			}
		};
		open.setEnabled(one && op.canOpen(sel.get(0).record()));
		if (!open.isEnabled()) {
			open.setToolTipText("Not available: copy the name, or see " + OpenFeedback.CONFIG_PAGE_NAME + " and the view menu action \"" //$NON-NLS-1$ //$NON-NLS-2$
					+ OpenFeedback.REPORT_ACTION_NAME + "\"."); //$NON-NLS-1$
		}
		m.add(open);
		m.add(new Separator());
		Action copyName = new Action("Copy Qualified Name\tCtrl+C") { //$NON-NLS-1$
			@Override
			public void run() {
				copyQualifiedName();
			}
		};
		copyName.setEnabled(!sel.isEmpty());
		m.add(copyName);
		Action copyPath = new Action("Copy Path (path/name)") { //$NON-NLS-1$
			@Override
			public void run() {
				copyPath();
			}
		};
		copyPath.setEnabled(!sel.isEmpty());
		m.add(copyPath);
		Action details = new Action("Show Details...") { //$NON-NLS-1$
			@Override
			public void run() {
				showDetails();
			}
		};
		details.setEnabled(one);
		m.add(details);
		m.add(new Separator());
		Action report = new Action("Copy scan report") { //$NON-NLS-1$
			@Override
			public void run() {
				copyScanReport();
			}
		};
		report.setEnabled(shownReport != null);
		m.add(report);
		m.add(new Action("Copy scan trace") { //$NON-NLS-1$
			@Override
			public void run() {
				copyScanTrace();
			}
		});
		Action rescan = new Action("Rescan this server") { //$NON-NLS-1$
			@Override
			public void run() {
				toggleScan();
			}
		};
		rescan.setEnabled(canScan() && !scanning);
		m.add(rescan);
	}

	@Override
	public void setFocus() {
		if (search != null && !search.isDisposed()) {
			search.setFocus();
		}
	}

	private void dispose0() {
		disposed = true;
		sequencer.invalidateAll();
		if (debouncer != null) {
			debouncer.cancel();
		}
		services.profiles().removeChangeListener(profilesListener);
		services.removeCacheListener(cacheListener);
		services.scanService().ifPresent(s -> s.removeListener(scanListener));
		try {
			InstanceScope.INSTANCE.getNode(Activator.PLUGIN_ID).removePreferenceChangeListener(prefListener);
		} catch (RuntimeException e) {
			// node already removed during shutdown
		}
		closeSnapshot();
		if (clipboard != null) {
			clipboard.dispose();
		}
	}

	// ------------------------------------------------------------------------------------------------ profiles

	private void refreshProfiles() {
		profiles = new ArrayList<>(services.profiles().list());
		String keep = selectedProfile != null ? selectedProfile.id() : services.profiles().lastSelectedId().orElse(null);
		profileCombo.removeAll();
		int sel = -1;
		for (int i = 0; i < profiles.size(); i++) {
			ServerProfile p = profiles.get(i);
			profileCombo.add(p.name() + "  (" + p.baseUrl() + ")"); //$NON-NLS-1$ //$NON-NLS-2$
			if (p.id().equals(keep)) {
				sel = i;
			}
		}
		if (sel < 0 && !profiles.isEmpty()) {
			sel = 0;
		}
		if (sel >= 0) {
			profileCombo.select(sel);
		}
		ServerProfile now = sel >= 0 ? profiles.get(sel) : null;
		boolean changed = now == null ? selectedProfile != null
				: selectedProfile == null || !selectedProfile.id().equals(now.id());
		boolean edited = !changed && now != null && !now.equals(selectedProfile);
		boolean exclusionsEdited = edited && !now.excludedPackages().equals(selectedProfile.excludedPackages());
		selectedProfile = now;
		testButton.setEnabled(now != null);
		if (changed) {
			onProfileChanged();
		} else if (edited) {
			if (exclusionsEdited) {
				reloadIndex(false); // the profile's exclusion list changed: hide/show packages without a rescan
			}
			updateStatus();
		}
		updateScanUi();
	}

	private void onProfileSelected(int idx) {
		if (idx < 0 || idx >= profiles.size()) {
			return;
		}
		ServerProfile p = profiles.get(idx);
		if (selectedProfile != null && selectedProfile.id().equals(p.id())) {
			return;
		}
		selectedProfile = p;
		testButton.setEnabled(true);
		onProfileChanged();
		try {
			services.profiles().setLastSelectedId(p.id());
		} catch (RuntimeException e) {
			Activator.logWarning("Could not remember the selected server", e); //$NON-NLS-1$
			showMessage(IStatus.WARNING, "The selection could not be saved and will not be remembered after a restart."); //$NON-NLS-1$
		}
	}

	private void onProfileChanged() {
		connection = selectedProfile == null ? Connection.NO_SERVER : Connection.NOT_TESTED;
		scanning = false;
		progressText = ""; //$NON-NLS-1$
		shownReport = null; // filled from the snapshot opened off the UI thread (see swapSnapshot)
		testSeq++; // a pending connection test belongs to the previous profile
		showMessage(IStatus.OK, ""); //$NON-NLS-1$
		if (selectedProfile != null) {
			Optional<ScanService> ss = services.scanService();
			if (ss.isPresent()) {
				scanning = ss.get().activeScan(selectedProfile.id()).isPresent();
				if (scanning) {
					progressText = "Scanning..."; //$NON-NLS-1$
				}
			}
		}
		updateScanUi();
		reloadIndex(true);
	}

	private void openPreferences(String pageId) {
		PreferencesUtil.createPreferenceDialogOn(getSite().getShell(), pageId, null, null).open();
	}

	// ------------------------------------------------------------------------------------------------ index

	/** Drops the in-memory snapshot and any results (never touches the disk). */
	private void dropIndex() {
		loadSeq++;
		sequencer.invalidateAll();
		swapSnapshot(null, FilterOptions.empty());
		relevance = List.of();
		shownItems = List.of();
	}

	/**
	 * Re-opens the current index of the selected profile in a background job (no index I/O on the UI thread).
	 *
	 * @param clear true when the profile changed or the cache was cleared: the previous results are dropped at once so
	 *              that results of another profile never flash while the new index loads
	 */
	private void reloadIndex(boolean clear) {
		final ServerProfile p = selectedProfile;
		loadSeq++;
		sequencer.invalidateAll();
		if (clear || p == null) {
			dropIndex();
		}
		final int mySeq = loadSeq;
		if (p == null) {
			indexLoading = false;
			onIndexChanged();
			return;
		}
		Optional<IndexStore> store = services.indexStore(p.id());
		if (store.isEmpty()) {
			swapSnapshot(null, FilterOptions.empty());
			indexLoading = false;
			showMessage(IStatus.WARNING, "The index store is not available in this build."); //$NON-NLS-1$
			onIndexChanged();
			return;
		}
		indexLoading = true;
		if (clear) {
			onIndexChanged(); // shows the "Opening index..." hint instead of stale results
		} else {
			updateStatus();
		}
		Job job = new Job("FuzzyFind: open index") { //$NON-NLS-1$
			@Override
			protected IStatus run(IProgressMonitor monitor) {
				Optional<IndexSnapshot> snap = Optional.empty();
				FilterOptions fo = FilterOptions.empty();
				String error = null;
				final PackageExclusions ex = PackageExclusions.forProfile(ExclusionSettings.load(), p);
				try {
					snap = store.get().openCurrent();
					if (snap.isPresent()) {
						fo = FilterOptions.from(snap.get().artifacts(), ex);
					}
				} catch (java.io.IOException | RuntimeException e) {
					Activator.logWarning("Could not open the index", e); //$NON-NLS-1$
					error = "Could not read the local index: " + e.getClass().getSimpleName() //$NON-NLS-1$
							+ ". Rescan to rebuild it."; //$NON-NLS-1$
				}
				final Optional<IndexSnapshot> fs = snap;
				final FilterOptions ffo = fo;
				final String ferr = error;
				if (display.isDisposed()) {
					fs.ifPresent(IndexSnapshot::close);
				} else {
					display.asyncExec(() -> {
						if (disposed || mySeq != loadSeq) {
							fs.ifPresent(IndexSnapshot::close);
							return;
						}
						indexLoading = false;
						exclusions = ex;
						swapSnapshot(fs.orElse(null), ffo);
						if (ferr != null) {
							showMessage(IStatus.ERROR, ferr);
						} else if (!ex.warnings().isEmpty()) {
							showMessage(IStatus.WARNING, ex.warnings().get(0)
									+ " Check Preferences > FuzzyFind > Exclusions."); //$NON-NLS-1$
						}
						onIndexChanged();
					});
				}
				return Status.OK_STATUS;
			}
		};
		job.setSystem(true);
		job.schedule();
	}

	private void swapSnapshot(IndexSnapshot s, FilterOptions fo) {
		IndexSnapshot old = snapshot;
		snapshot = s;
		index = s == null ? null : s.artifacts();
		options = fo;
		if (old != null && old != s) {
			old.close();
		}
		if (s != null && s.report().isPresent() && (shownReport == null
				|| s.report().get().endedAt().isAfter(shownReport.endedAt()))) {
			shownReport = s.report().get();
		}
	}

	private void closeSnapshot() {
		if (snapshot != null) {
			snapshot.close();
			snapshot = null;
			index = null;
		}
	}

	private void onIndexChanged() {
		String type = ""; //$NON-NLS-1$
		int ti = typeCombo.getSelectionIndex();
		if (ti > 0 && ti - 1 < lastTypeIds.size()) {
			type = lastTypeIds.get(ti - 1);
		} else if (ti <= 0 && !typeFilterTouched) {
			type = GeneralSettings.load().defaultTypeFilter();
		}
		String pkg = packageCombo.getSelectionIndex() > 0 ? packageCombo.getText() : ""; //$NON-NLS-1$
		resetFilterCombos(options, type, pkg);
		updateStatus();
		runSearchNow();
	}

	private final List<String> lastTypeIds = new ArrayList<>();
	private boolean typeFilterTouched;

	private void resetFilterCombos(FilterOptions fo, String selectType, String selectPackage) {
		updatingFilters = true;
		try {
			doResetFilterCombos(fo, selectType, selectPackage);
		} finally {
			updatingFilters = false;
		}
	}

	private void doResetFilterCombos(FilterOptions fo, String selectType, String selectPackage) {
		typeCombo.removeAll();
		typeCombo.add("All types"); //$NON-NLS-1$
		lastTypeIds.clear();
		int ts = 0;
		for (org.brlog.fuzzyfind.model.ArtifactType t : fo.types()) {
			typeCombo.add(t.displayName());
			lastTypeIds.add(t.id());
			if (t.id().equals(selectType)) {
				ts = lastTypeIds.size();
			}
		}
		typeCombo.select(ts);
		packageCombo.removeAll();
		packageCombo.add("All packages"); //$NON-NLS-1$
		int ps = 0;
		for (String p : fo.packages()) {
			packageCombo.add(p);
			if (p.equals(selectPackage)) {
				ps = packageCombo.getItemCount() - 1;
			}
		}
		packageCombo.select(ps);
		String ns = namespaceCombo.getText();
		namespaceCombo.removeAll();
		for (String n : fo.namespaces()) {
			namespaceCombo.add(n);
		}
		namespaceCombo.setText(ns);
	}

	// ------------------------------------------------------------------------------------------------ search

	private SearchQuery buildQuery(GeneralSettings gs) {
		SearchQuery.Builder b = SearchQuery.builder().text(search.getText()).limit(gs.resultLimit());
		int ti = typeCombo.getSelectionIndex();
		if (ti > 0 && ti - 1 < options.types().size()) {
			b.types(List.of(options.types().get(ti - 1)));
		}
		if (packageCombo.getSelectionIndex() > 0) {
			b.packages(List.of(packageCombo.getText()));
		}
		b.namespacePrefix(namespaceCombo.getText().trim());
		b.filter(ItemFilter.excludeFolders()); // folders are not items
		if (exclusions.hasRules()) {
			b.filter(new PackageExclusionFilter(exclusions)); // excluded packages are hidden even before a rescan
		}
		return b.build();
	}

	private void runSearchNow() {
		if (disposed || !initialized) {
			return;
		}
		debouncer.cancel();
		if (index == null) {
			sequencer.invalidateAll();
			relevance = List.of();
			showResultsUi(SearchResult.empty());
			return;
		}
		Optional<SearchEngine> engine = services.searchEngine();
		if (engine.isEmpty()) {
			showMessage(IStatus.WARNING, "The search engine is not available in this build."); //$NON-NLS-1$
			return;
		}
		final GeneralSettings gs = GeneralSettings.load();
		debouncer.setDelayMillis(gs.debounceMs());
		final SearchQuery q = buildQuery(gs);
		final ArtifactIndex idx = index;
		final QuerySequencer.Ticket ticket = sequencer.next();
		final SearchEngine se = engine.get();
		Job job = new Job("FuzzyFind: search") { //$NON-NLS-1$
			@Override
			protected IStatus run(IProgressMonitor monitor) {
				try {
					final SearchResult r = se.search(q, List.of(idx), ticket);
					if (ticket.isCurrent() && !display.isDisposed()) {
						display.asyncExec(() -> {
							if (!disposed && ticket.isCurrent()) {
								relevance = r.items();
								showResultsUi(r);
							}
						});
					}
				} catch (RuntimeException e) {
					if (ticket.isCurrent()) {
						Activator.logWarning("Search failed", e); //$NON-NLS-1$
						if (!display.isDisposed()) {
							display.asyncExec(() -> {
								if (!disposed && ticket.isCurrent()) {
									showMessage(IStatus.ERROR, "Search failed: " + e.getClass().getSimpleName()); //$NON-NLS-1$
								}
							});
						}
					}
				}
				return Status.OK_STATUS;
			}
		};
		job.setSystem(true);
		job.schedule();
	}

	private void showResultsUi(SearchResult r) {
		List<ScoredArtifact> shown = ordering.apply(relevance);
		shownItems = shown;
		viewer.setInput(ResultsContent.toArray(shown));
		viewer.setItemCount(shown.size());
		viewer.getTable().clearAll();
		updateStack(shown.size());
		resultSummary = StatusTextComposer.resultsSummary(shown.size(), r.totalMatches(), r.isCancelled());
		updateStatus();
	}

	private String resultSummary = ""; //$NON-NLS-1$

	private void applyOrdering() {
		List<ScoredArtifact> shown = ordering.apply(relevance);
		shownItems = shown;
		viewer.setInput(ResultsContent.toArray(shown));
		viewer.setItemCount(shown.size());
		viewer.getTable().clearAll();
	}

	private void updateSortIndicator() {
		Table t = viewer.getTable();
		ResultColumn c = ordering.column();
		if (c == null) {
			t.setSortColumn(null);
			t.setSortDirection(SWT.NONE);
		} else {
			t.setSortColumn(columns.get(c.ordinal()));
			t.setSortDirection(ordering.isDescending() ? SWT.DOWN : SWT.UP);
		}
	}

	private void updateStack(int resultCount) {
		String text = null;
		if (profiles.isEmpty()) {
			text = "No servers configured. Click \"Manage profiles...\" to add one."; //$NON-NLS-1$
		} else if (indexLoading) {
			text = "Opening index..."; //$NON-NLS-1$
		} else if (index == null) {
			text = "No index yet. Choose a server and click Rescan."; //$NON-NLS-1$
		} else if (resultCount == 0) {
			text = "No matching artifacts."; //$NON-NLS-1$
		}
		if (text == null) {
			stackLayout.topControl = viewer.getTable();
		} else {
			hint.setText(text);
			stackLayout.topControl = hint;
		}
		stack.layout();
	}

	private void applySettings() {
		GeneralSettings gs = GeneralSettings.load();
		for (ResultLabelProvider lp : labelProviders) {
			lp.setHighlight(gs.highlight());
		}
		if (debouncer != null) {
			debouncer.setDelayMillis(gs.debounceMs());
		}
	}

	private void focusTable() {
		Table t = viewer.getTable();
		if (t.getItemCount() > 0) {
			t.setFocus();
			if (t.getSelectionCount() == 0) {
				t.setSelection(0);
				t.notifyListeners(SWT.Selection, new org.eclipse.swt.widgets.Event());
			}
		}
	}

	// ------------------------------------------------------------------------------------------------ actions

	private List<ScoredArtifact> selection() {
		// The table is SWT.VIRTUAL: rows that were never materialised are not in the viewer's selection, so map the
		// table's selected row indices onto the displayed result list instead.
		List<ScoredArtifact> l = new ArrayList<>();
		for (int i : viewer.getTable().getSelectionIndices()) {
			if (i >= 0 && i < shownItems.size()) {
				l.add(shownItems.get(i));
			}
		}
		return l;
	}

	private void copyText(java.util.function.Function<ArtifactRecord, String> f) {
		List<ScoredArtifact> sel = selection();
		if (sel.isEmpty()) {
			return;
		}
		StringBuilder sb = new StringBuilder();
		for (ScoredArtifact s : sel) {
			if (sb.length() > 0) {
				sb.append(System.lineSeparator());
			}
			sb.append(org.brlog.fuzzyfind.model.SafeText.sanitizeName(f.apply(s.record())));
		}
		clipboard.setContents(new Object[] { sb.toString() }, new Transfer[] { TextTransfer.getInstance() });
	}

	private void copyQualifiedName() {
		copyText(ArtifactFormat::qualifiedName);
	}

	private void copyPath() {
		copyText(ArtifactFormat::copyPath);
	}

	private void copyScanReport() {
		if (shownReport == null || clipboard == null) {
			return;
		}
		clipboard.setContents(new Object[] { StatusTextComposer.fullReport(shownReport, ZoneId.systemDefault(), index) },
				new Transfer[] { TextTransfer.getInstance() });
	}

	private void copyScanTrace() {
		if (clipboard == null) {
			return;
		}
		String profileId = selectedProfile != null ? selectedProfile.id() : shownReport != null ? shownReport.profileId() : null;
		Optional<String> trace = profileId == null ? Optional.empty()
				: services.scanService().flatMap(s -> s.lastScanTrace(profileId));
		if (trace.isEmpty()) {
			showMessage(IStatus.INFO, "No scan trace available: run a scan first (traces are kept in memory until the workbench is closed)."); //$NON-NLS-1$
			return;
		}
		clipboard.setContents(new Object[] { trace.get() }, new Transfer[] { TextTransfer.getInstance() });
		showMessage(IStatus.INFO, "Scan trace copied to the clipboard. It contains short redacted samples of server responses: review it before sharing."); //$NON-NLS-1$
	}

	private void showDetails() {
		List<ScoredArtifact> sel = selection();
		if (sel.size() == 1) {
			new ArtifactDetailsDialog(getSite().getShell(), sel.get(0).record()).open();
		}
	}

	private void openSelected() {
		List<ScoredArtifact> sel = selection();
		if (sel.isEmpty()) {
			return;
		}
		ArtifactRecord rec = sel.get(0).record();
		OpenResult r = services.openers().open(rec);
		if (r.isOpened()) {
			showMessage(IStatus.OK, ""); //$NON-NLS-1$
		} else {
			boolean copied = false;
			if (clipboard != null) {
				clipboard.setContents(new Object[] { org.brlog.fuzzyfind.model.SafeText.sanitizeName(rec.id().qualifiedName()) }, new Transfer[] { TextTransfer.getInstance() });
				copied = true;
			}
			showMessage(IStatus.INFO, OpenFeedback.unsupportedWithCopy(r, copied));
		}
	}

	private void copyDesignerReport() {
		if (clipboard == null) {
			return;
		}
		try {
			String text = ProbeReport.format(ProbeCollector.collect(), System.getProperty("user.home"), //$NON-NLS-1$
					System.getProperty("user.name")); //$NON-NLS-1$
			clipboard.setContents(new Object[] { text }, new Transfer[] { TextTransfer.getInstance() });
			showMessage(IStatus.INFO, "Designer integration report copied to the clipboard (" + text.length() //$NON-NLS-1$
					+ " characters). Paste it into a message to the plug-in author."); //$NON-NLS-1$
		} catch (RuntimeException | LinkageError e) {
			Activator.logWarning("Could not build the Designer integration report", e); //$NON-NLS-1$
			showMessage(IStatus.WARNING, "Could not build the Designer integration report: " + e.getClass().getSimpleName()); //$NON-NLS-1$
		}
	}

	private boolean canScan() {
		return selectedProfile != null && services.scanService().isPresent();
	}

	private void toggleScan() {
		Optional<ScanService> ss = services.scanService();
		if (selectedProfile == null || ss.isEmpty()) {
			showMessage(IStatus.WARNING, selectedProfile == null ? "Choose a server first." //$NON-NLS-1$
					: "Scanning is not available in this build."); //$NON-NLS-1$
			return;
		}
		if (scanning) {
			ss.get().cancel(selectedProfile.id());
			return;
		}
		try {
			ss.get().start(selectedProfile.id());
			scanning = true;
			progressText = "Starting scan..."; //$NON-NLS-1$
			showMessage(IStatus.OK, ""); //$NON-NLS-1$
			updateScanUi();
		} catch (ScanAlreadyRunningException e) {
			scanning = true;
			updateScanUi();
		} catch (RuntimeException e) {
			Activator.logWarning("Could not start scan", e); //$NON-NLS-1$
			showMessage(IStatus.ERROR, "Could not start the scan: " + e.getClass().getSimpleName()); //$NON-NLS-1$
		}
	}

	private void testConnection() {
		if (selectedProfile == null) {
			return;
		}
		connection = Connection.TESTING;
		updateStatus();
		testButton.setEnabled(false);
		final int token = ++testSeq;
		final String testedId = selectedProfile.id();
		boolean started = ConnectionTester.test(selectedProfile, services.credentials(), display, status -> {
			if (disposed) {
				return;
			}
			if (token != testSeq || selectedProfile == null || !selectedProfile.id().equals(testedId)) {
				return; // result of a test for a profile that is no longer selected: drop it
			}
			testButton.setEnabled(selectedProfile != null);
			connection = status.isOk() ? Connection.CONNECTED : Connection.FAILED;
			showMessage(status.isOk() ? IStatus.INFO : IStatus.ERROR, ConnectionTester.describe(status));
			updateStatus();
		});
		if (!started) {
			connection = Connection.NOT_TESTED;
			testButton.setEnabled(true);
			showMessage(IStatus.WARNING, "Connection testing is not available in this build."); //$NON-NLS-1$
			updateStatus();
		}
	}

	private void clearCache() {
		if (!MessageDialog.openConfirm(getSite().getShell(), "Clear cache", //$NON-NLS-1$
				"Delete the cached index of all servers? Search stays empty until you rescan.")) { //$NON-NLS-1$
			return;
		}
		showMessage(IStatus.INFO, "Clearing the cache..."); //$NON-NLS-1$
		// The deletion (and waiting for cancelled scans) runs in a job; the cache listener drops the snapshot first
		// and reloads the view afterwards, so the same path also serves the Cache preference page.
		Job job = new Job("FuzzyFind: clear cache") { //$NON-NLS-1$
			@Override
			protected IStatus run(IProgressMonitor monitor) {
				String result;
				int severity;
				try {
					services.clearCache(null);
					result = "Cache cleared."; //$NON-NLS-1$
					severity = IStatus.INFO;
				} catch (java.io.IOException | RuntimeException e) {
					Activator.logWarning("Could not clear cache", e); //$NON-NLS-1$
					result = "The cache could not be cleared completely: " + e.getClass().getSimpleName(); //$NON-NLS-1$
					severity = IStatus.ERROR;
				}
				final String text = result;
				final int sev = severity;
				if (!display.isDisposed()) {
					display.asyncExec(() -> {
						if (!disposed) {
							showMessage(sev, text);
						}
					});
				}
				return Status.OK_STATUS;
			}
		};
		job.setUser(false);
		job.schedule();
	}

	// ------------------------------------------------------------------------------------------------ status

	private void updateScanUi() {
		if (scanAction == null) {
			return;
		}
		ISharedImages si = PlatformUI.getWorkbench().getSharedImages();
		if (scanning) {
			scanAction.setText("Cancel Scan"); //$NON-NLS-1$
			scanAction.setToolTipText("Cancel the running scan; the previous index stays in use"); //$NON-NLS-1$
			ImageDescriptor stop = si.getImageDescriptor(ISharedImages.IMG_ELCL_STOP);
			scanAction.setImageDescriptor(stop);
			scanAction.setEnabled(true);
		} else {
			scanAction.setText("Rescan"); //$NON-NLS-1$
			scanAction.setToolTipText("Rescan the selected server into a new index (read-only)"); //$NON-NLS-1$
			scanAction.setImageDescriptor(si.getImageDescriptor(ISharedImages.IMG_ELCL_SYNCED));
			scanAction.setEnabled(canScan());
		}
		if (progressBar != null && !progressBar.isDisposed()) {
			GridData g = (GridData) progressBar.getLayoutData();
			g.exclude = !scanning;
			progressBar.setVisible(scanning);
			if (scanning && progressBar.getSelection() == 0) {
				progressBar.setMaximum(100);
			}
			progressBar.getParent().layout();
		}
		updateStatus();
	}

	private void updateStatus() {
		if (statusLabel == null || statusLabel.isDisposed()) {
			return;
		}
		String text;
		if (scanning) {
			text = progressText;
		} else {
			text = StatusTextComposer.compose(connection, shownReport, index == null ? -1 : options.itemCount(),
					ZoneId.systemDefault());
			if (!resultSummary.isEmpty()) {
				text += "  |  " + resultSummary; //$NON-NLS-1$
			}
		}
		statusLabel.setText(text);
		String key = connection == Connection.CONNECTED ? IconKeys.SERVER_OK
				: connection == Connection.FAILED ? IconKeys.SERVER_ERROR : IconKeys.SERVER_OFF;
		Image img = Images.get(key);
		statusLabel.setImage(img);
		statusLabel.setToolTipText(StatusTextComposer.tooltip(shownReport, 20));
		boolean bad = !scanning && shownReport != null
				&& (shownReport.status() == ScanStatus.FAILED || shownReport.status() == ScanStatus.PARTIAL);
		statusLabel.setForeground(!bad ? null
				: display.getSystemColor(shownReport.status() == ScanStatus.FAILED ? SWT.COLOR_RED : SWT.COLOR_DARK_YELLOW));
		if (copyReportAction != null) {
			copyReportAction.setEnabled(shownReport != null);
		}
		statusLabel.getParent().layout();
	}

	private void showMessage(int severity, String text) {
		if (messageLabel == null || messageLabel.isDisposed()) {
			return;
		}
		boolean show = text != null && !text.isEmpty();
		messageLabel.setText(show ? text : ""); //$NON-NLS-1$
		int icon = severity == IStatus.ERROR ? SWT.ICON_ERROR
				: severity == IStatus.WARNING ? SWT.ICON_WARNING : SWT.ICON_INFORMATION;
		messageLabel.setImage(show ? display.getSystemImage(icon) : null);
		((GridData) messageLabel.getLayoutData()).exclude = !show;
		messageLabel.setVisible(show);
		messageLabel.getParent().layout();
		if (show && severity >= IStatus.WARNING) {
			Activator.logWarning("View message: " + text, null); //$NON-NLS-1$
		}
	}

	private static String firstError(ScanReport r) {
		return r.errors().isEmpty() ? "" : r.errors().get(0); //$NON-NLS-1$
	}
}
