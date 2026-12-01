package com.pixeldweller.apirevue.ui;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbAwareToggleAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.SimpleToolWindowPanel;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.DoubleClickListener;
import com.intellij.ui.PopupHandler;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.tree.TreeUtil;
import com.pixeldweller.apirevue.contract.ApiReVueScanner;
import com.pixeldweller.apirevue.generate.FrontendCodeGenerator;
import com.pixeldweller.apirevue.generate.WafTestGenerator;
import com.pixeldweller.apirevue.model.CheckNode;
import com.pixeldweller.apirevue.model.GenerateRequest;
import com.pixeldweller.apirevue.model.NavTarget;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.pixeldweller.apirevue.settings.ApiReVueConfigurable;
import com.pixeldweller.apirevue.settings.ApiReVueSettings;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.function.Function;

public final class ApiReVuePanel extends SimpleToolWindowPanel implements Disposable {

    private static final Logger LOG = Logger.getInstance(ApiReVuePanel.class);

    private final Project project;
    private final DefaultTreeModel treeModel = new DefaultTreeModel(new DefaultMutableTreeNode());
    private final Tree tree = new Tree(treeModel);
    private final JBLabel statusLabel = new JBLabel("Scan to check the API contract between backend and frontend.");
    private final SearchTextField searchField = new SearchTextField(false);
    private ApiReVueScanner.Result result;
    private boolean onlyProblems;
    private String filter = "";

    public ApiReVuePanel(Project project) {
        super(true, true);
        this.project = project;

        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setCellRenderer(new NodeRenderer());
        new DoubleClickListener() {
            @Override
            protected boolean onDoubleClick(@NotNull MouseEvent event) {
                var node = selectedNode();
                if (node == null) return false;
                var target = node.backend() != null ? node.backend() : node.frontend();
                if (target == null) return false;
                target.navigate(project);
                return true;
            }
        }.installOn(tree);

        var nodeActions = nodeActions();
        var popup = new DefaultActionGroup();
        popup.addAll(nodeActions.getChildActionsOrStubs());
        popup.addSeparator();
        popup.add(new AllowMultipleServicesAction());
        popup.add(new NodeAction("Exclude Folder from Scan…", AllIcons.Actions.Cancel,
                node -> node.frontend() instanceof NavTarget.FileTarget target && result != null && result.frontend() != null
                        ? () -> excludeFolder(target.file()) : null));
        PopupHandler.installPopupMenu(tree, popup, "APIReVuePopup");

        var toolbarGroup = new DefaultActionGroup();
        toolbarGroup.add(DumbAwareAction.create("Scan", AllIcons.Actions.Refresh, e -> scan()));
        toolbarGroup.add(new DumbAwareToggleAction("Show Only Problems", null, AllIcons.General.Filter) {
            @Override
            public boolean isSelected(@NotNull AnActionEvent e) { return onlyProblems; }

            @Override
            public void setSelected(@NotNull AnActionEvent e, boolean state) {
                onlyProblems = state;
                rebuildTree();
            }

            @Override
            public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
        });
        toolbarGroup.add(DumbAwareAction.create("Expand All", AllIcons.Actions.Expandall, e -> TreeUtil.expandAll(tree)));
        toolbarGroup.add(DumbAwareAction.create("Collapse All", AllIcons.Actions.Collapseall, e -> TreeUtil.collapseAll(tree, 0)));
        toolbarGroup.addSeparator();
        toolbarGroup.addAll(nodeActions.getChildActionsOrStubs());
        toolbarGroup.add(new DumbAwareAction("Generate WAF Training Tests",
                "One JUnit test per REST endpoint (with the logins its @PreAuthorize needs) to train a WAF on staging",
                AllIcons.Nodes.Test) {
            @Override
            public void update(@NotNull AnActionEvent e) {
                e.getPresentation().setEnabled(result != null && !result.controllers().isEmpty());
            }

            @Override
            public void actionPerformed(@NotNull AnActionEvent e) {
                if (result != null) {
                    new WafTestGenerator(project, ApiReVueSettings.getInstance(project).getState()).generate(result.controllers());
                }
            }

            @Override
            public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
        });
        toolbarGroup.addSeparator();
        toolbarGroup.add(DumbAwareAction.create("Settings", AllIcons.General.Settings,
                e -> ShowSettingsUtil.getInstance().showSettingsDialog(project, ApiReVueConfigurable.class)));

        var toolbar = ActionManager.getInstance().createActionToolbar("APIReVue", toolbarGroup, true);
        toolbar.setTargetComponent(this);
        setToolbar(toolbar.getComponent());

        searchField.getTextEditor().getEmptyText().setText("Filter controllers or endpoints");
        searchField.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                filter = searchField.getText().trim().toLowerCase(Locale.ROOT);
                rebuildTree();
            }
        });
        searchField.setBorder(JBUI.Borders.empty(2, 4));

        statusLabel.setBorder(JBUI.Borders.empty(4, 8));
        var content = new JPanel(new BorderLayout());
        content.add(searchField, BorderLayout.NORTH);
        content.add(ScrollPaneFactory.createScrollPane(tree, true), BorderLayout.CENTER);
        content.add(statusLabel, BorderLayout.SOUTH);
        setContent(content);
    }

    private DefaultActionGroup nodeActions() {
        var group = new DefaultActionGroup();
        group.add(new NodeAction("Go to Backend", AllIcons.Nodes.Class,
                node -> node.backend() == null ? null : () -> node.backend().navigate(project)));
        group.add(new NodeAction("Go to Frontend", AllIcons.FileTypes.JavaScript,
                node -> node.frontend() == null ? null : () -> node.frontend().navigate(project)));
        group.add(new NodeAction("Generate Missing Frontend Code", AllIcons.Actions.AddFile,
                node -> node.generate() == null || result == null || result.frontend() == null
                        ? null : () -> generate(node.generate())));
        return group;
    }

    // ── Scan ────────────────────────────────────────────────────────────────────

    public void scan() {
        statusLabel.setText("Scanning…");
        ReadAction.nonBlocking(() -> ApiReVueScanner.scan(project))
                .inSmartMode(project)
                .expireWith(this)
                .finishOnUiThread(ModalityState.any(), this::show)
                .submit(AppExecutorUtil.getAppExecutorService())
                .onError(this::scanFailed);
    }

    /** Without this the status would stay at "Scanning…" forever. */
    private void scanFailed(Throwable error) {
        if (error instanceof CancellationException) return; // panel disposed or superseded
        LOG.error("APIReVue scan failed", error);
        ApplicationManager.getApplication().invokeLater(
                () -> statusLabel.setText("Scan failed: " + error + " (see idea.log)"),
                ModalityState.any(), project.getDisposed());
    }

    private void show(ApiReVueScanner.Result result) {
        this.result = result;
        rebuildTree();
        var frontend = result.frontend() == null ? "not found" : result.frontend().root().getPath();
        statusLabel.setText(result.summary() + "   ·   Frontend: " + frontend);
    }

    private void rebuildTree() {
        var root = new DefaultMutableTreeNode();
        if (result != null) {
            for (var node : result.nodes()) {
                if (filter.isEmpty() || node.kind() != CheckNode.Kind.CONTROLLER) addNode(root, node);
                else addFiltered(root, node);
            }
        }
        treeModel.setRoot(root);
        TreeUtil.expand(tree, onlyProblems ? 3 : filter.isEmpty() ? 1 : 2);
    }

    /** Controller name matches → whole controller; otherwise only its endpoints that match (e.g. "/api/users"). */
    private void addFiltered(DefaultMutableTreeNode parent, CheckNode controller) {
        if (matchesFilter(controller)) {
            addNode(parent, controller);
            return;
        }
        var endpoints = controller.children().stream()
                .filter(c -> c.kind() == CheckNode.Kind.ENDPOINT && matchesFilter(c))
                .toList();
        if (endpoints.isEmpty() || (onlyProblems && !controller.status().isProblem())) return;
        var treeNode = new DefaultMutableTreeNode(controller);
        parent.add(treeNode);
        for (var child : controller.children()) {
            if (child.kind() != CheckNode.Kind.ENDPOINT || endpoints.contains(child)) addNode(treeNode, child);
        }
    }

    private boolean matchesFilter(CheckNode node) {
        return node.title().toLowerCase(Locale.ROOT).contains(filter);
    }

    private void addNode(DefaultMutableTreeNode parent, CheckNode node) {
        if (onlyProblems && !node.status().isProblem()) return;
        var treeNode = new DefaultMutableTreeNode(node);
        parent.add(treeNode);
        for (var child : node.children()) addNode(treeNode, child);
    }

    private void generate(GenerateRequest request) {
        var generator = new FrontendCodeGenerator(project, result.frontend(), ApiReVueSettings.getInstance(project).getState());
        switch (request) {
            case GenerateRequest.ServiceFor r -> generator.generateService(r.controller(), r.serviceName());
            case GenerateRequest.ModelFor r -> generator.generateModel(r.dto());
            case GenerateRequest.MethodFor r -> generator.generateMethod(r.controller(), r.endpoint(), r.target());
        }
        scan();
    }

    /** Asks which folder to exclude — pre-filled with the file's folder relative to the frontend — and rescans. */
    private void excludeFolder(VirtualFile file) {
        var root = result.frontend().root();
        var folder = file.getParent();
        var relative = folder == null ? null : VfsUtilCore.getRelativePath(folder, root, '/');
        var suggestion = relative == null || relative.isEmpty() ? (folder == null ? file.getPath() : folder.getPath()) : relative;

        var entry = Messages.showInputDialog(project,
                "Folder (or glob) to skip in the frontend scan, relative to " + root.getPath() + ":\n"
                        + "e.g. a name like 'assets', a path like 'src/legacy' or a glob like '**/static/assets'.",
                "Exclude from APIReVue Scan", null, suggestion, null);
        if (entry == null || entry.isBlank()) return;
        ApiReVueSettings.getInstance(project).getState().addExcludedFolder(entry);
        scan();
    }

    private CheckNode selectedNode() {
        var path = tree.getSelectionPath();
        if (path == null) return null;
        return path.getLastPathComponent() instanceof DefaultMutableTreeNode treeNode
                && treeNode.getUserObject() instanceof CheckNode node ? node : null;
    }

    @Override
    public void dispose() {
    }

    // ── Actions & rendering ─────────────────────────────────────────────────────

    /** Action on the selected node; {@code resolver} returns null when not applicable. */
    private final class NodeAction extends DumbAwareAction {
        private final Function<CheckNode, Runnable> resolver;

        NodeAction(String text, Icon icon, Function<CheckNode, Runnable> resolver) {
            super(text, null, icon);
            this.resolver = resolver;
        }

        private Runnable resolve() {
            var node = selectedNode();
            return node == null ? null : resolver.apply(node);
        }

        @Override
        public void update(@NotNull AnActionEvent e) {
            e.getPresentation().setEnabled(resolve() != null);
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent e) {
            var action = resolve();
            if (action != null) action.run();
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }
    }

    /**
     * Controller / service node: accept that several frontend services consume the controller. Stays a deviation
     * unless the correctly named service exists and calls it, too.
     */
    private final class AllowMultipleServicesAction extends DumbAwareToggleAction {
        AllowMultipleServicesAction() {
            super("Allow Multiple Services",
                    "Several frontend services may consume this controller (one of them must still be named correctly)",
                    AllIcons.Actions.GroupBy);
        }

        private String controller() {
            var node = selectedNode();
            return node == null ? null : node.controller();
        }

        @Override
        public void update(@NotNull AnActionEvent e) {
            super.update(e);
            var controller = controller();
            e.getPresentation().setEnabledAndVisible(controller != null);
        }

        @Override
        public boolean isSelected(@NotNull AnActionEvent e) {
            var controller = controller();
            return controller != null && ApiReVueSettings.getInstance(project).getState().allowsMultipleServices(controller);
        }

        @Override
        public void setSelected(@NotNull AnActionEvent e, boolean state) {
            var controller = controller();
            if (controller == null) return;
            ApiReVueSettings.getInstance(project).getState().setMultipleServicesAllowed(controller, state);
            scan();
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
    }

    private static final class NodeRenderer extends ColoredTreeCellRenderer {
        @Override
        public void customizeCellRenderer(@NotNull JTree tree, Object value, boolean selected, boolean expanded,
                                          boolean leaf, int row, boolean hasFocus) {
            if (!(value instanceof DefaultMutableTreeNode treeNode) || !(treeNode.getUserObject() instanceof CheckNode node)) return;
            setIcon(node.status().icon());
            append(node.title(), node.kind() == CheckNode.Kind.CONTROLLER
                    ? SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES
                    : SimpleTextAttributes.REGULAR_ATTRIBUTES);
            if (node.detail() != null) append("  " + node.detail(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
            if (node.generate() != null) append("  [generate]", SimpleTextAttributes.LINK_ATTRIBUTES);
        }
    }
}
