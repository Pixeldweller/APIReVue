package com.pixeldweller.apirevue.generate;

import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.util.PsiUtil;
import com.pixeldweller.apirevue.model.Backend;
import com.pixeldweller.apirevue.settings.ApiReVueSettings;
import org.jetbrains.jps.model.java.JavaResourceRootType;
import org.jetbrains.jps.model.java.JavaSourceRootType;
import org.jetbrains.jps.model.module.JpsModuleSourceRootType;

import java.io.IOException;
import java.util.*;

/**
 * Writes the WAF training tests into the test sources of the module(s) that contain the controllers:
 * {@code WafTrainingTestBase}, {@code WafTrainingRunner} (main), {@code waf-training.properties} and one
 * {@code <Controller>WafTest} per controller.
 * Existing files are never overwritten (only missing logins are appended to the properties file).
 */
public final class WafTestGenerator {

    private final Project project;
    private final ApiReVueSettings.State settings;

    public WafTestGenerator(Project project, ApiReVueSettings.State settings) {
        this.project = project;
        this.settings = settings;
    }

    /** Everything needed to write one module's files, collected under a read action. */
    private record Target(String moduleName, String testRoot, String resourceRoot, String packageName,
                          boolean textBlocks, boolean junitAvailable, boolean launcherAvailable,
                          List<Backend.Controller> controllers) {}

    public void generate(List<Backend.Controller> controllers) {
        var targets = ReadAction.compute(() -> targets(controllers));
        if (targets.isEmpty()) {
            notify("No controller found in a module with source roots — nothing generated.", NotificationType.WARNING);
            return;
        }
        for (var target : targets) write(target);
    }

    // ── Where to write ──────────────────────────────────────────────────────────

    private List<Target> targets(List<Backend.Controller> controllers) {
        var byModule = new LinkedHashMap<Module, List<Backend.Controller>>();
        var classes = new HashMap<Backend.Controller, PsiClass>();
        for (var controller : controllers) {
            var cls = controller.pointer().getElement();
            var module = cls == null ? null : ModuleUtilCore.findModuleForPsiElement(cls);
            if (module == null) continue;
            classes.put(controller, cls);
            byModule.computeIfAbsent(module, m -> new ArrayList<>()).add(controller);
        }

        var result = new ArrayList<Target>();
        for (var entry : byModule.entrySet()) {
            var module = entry.getKey();
            var moduleControllers = entry.getValue();
            var sample = classes.get(moduleControllers.getFirst());
            var sourceRoot = ProjectFileIndex.getInstance(project).getSourceRootForFile(sample.getContainingFile().getVirtualFile());

            var testRoot = root(module, JavaSourceRootType.TEST_SOURCE, sourceRoot, "java");
            var resourceRoot = root(module, JavaResourceRootType.TEST_RESOURCE, sourceRoot, "resources");
            if (testRoot == null || resourceRoot == null) continue;

            var packageName = settings.wafTestPackage != null && !settings.wafTestPackage.isBlank()
                    ? settings.wafTestPackage.trim()
                    : defaultPackage(moduleControllers);
            boolean textBlocks = PsiUtil.getLanguageLevel(sample).isAtLeast(LanguageLevel.JDK_15);
            var testScope = module.getModuleWithDependenciesAndLibrariesScope(true);
            var psi = JavaPsiFacade.getInstance(project);
            boolean junit = psi.findClass("org.junit.jupiter.api.Test", testScope) != null;
            boolean launcher = psi.findClass("org.junit.platform.launcher.core.LauncherFactory", testScope) != null;
            result.add(new Target(module.getName(), testRoot, resourceRoot, packageName, textBlocks, junit, launcher,
                    moduleControllers));
        }
        return result;
    }

    /** Existing test (resource) root, else the Maven/Gradle convention next to the production root. */
    private static String root(Module module, JpsModuleSourceRootType<?> type,
                               VirtualFile sourceRoot, String leaf) {
        var roots = ModuleRootManager.getInstance(module).getSourceRoots(type);
        if (!roots.isEmpty()) {
            return roots.stream()
                    .filter(r -> r.getPath().replace('\\', '/').endsWith("/test/" + leaf))
                    .findFirst().orElse(roots.getFirst()).getPath();
        }
        if (sourceRoot != null) {
            var path = sourceRoot.getPath();
            if (path.endsWith("/src/main/java")) return path.substring(0, path.length() - "main/java".length()) + "test/" + leaf;
        }
        var contentRoots = ModuleRootManager.getInstance(module).getContentRoots();
        return contentRoots.length == 0 ? null : contentRoots[0].getPath() + "/src/test/" + leaf;
    }

    /** Longest common package of the controllers + ".waf", e.g. com.example.shop.waf. */
    private static String defaultPackage(List<Backend.Controller> controllers) {
        List<String> common = null;
        for (var controller : controllers) {
            var qualified = Objects.requireNonNullElse(controller.qualifiedName(), controller.name());
            var parts = new ArrayList<>(List.of(qualified.split("\\.")));
            parts.removeLast(); // class name
            if (common == null) {
                common = parts;
            } else {
                int i = 0;
                while (i < common.size() && i < parts.size() && common.get(i).equals(parts.get(i))) i++;
                common = new ArrayList<>(common.subList(0, i));
            }
        }
        if (common == null || common.isEmpty()) return "waf";
        // com.example.shop.user + com.example.shop.order → com.example.shop; a single controller → its parent package
        if (controllers.size() == 1 && common.size() > 1) common = common.subList(0, common.size() - 1);
        return String.join(".", common) + ".waf";
    }

    // ── Writing ─────────────────────────────────────────────────────────────────

    private void write(Target target) {
        var code = new WafTestCode(target.textBlocks());
        var packageDir = target.testRoot() + (target.packageName().isEmpty() ? "" : "/" + target.packageName().replace('.', '/'));
        var files = new GeneratedFiles(update(packageDir));
        var firstFile = new VirtualFile[1];

        try {
            WriteCommandAction.writeCommandAction(project).withName("APIReVue: Generate WAF Training Tests").run(() -> {
                var dir = mkdirs(packageDir);
                var resources = mkdirs(target.resourceRoot());

                // the base class keeps the configured BASE_URL; customisations survive in the .bak copy
                firstFile[0] = files.write(dir, WafTestCode.BASE_CLASS + ".java",
                        old -> WafTestCode.withBaseUrlOf(old, WafTestCode.baseClass(target.packageName())), true);
                files.write(dir, WafTestCode.RUNNER_CLASS + ".java", old -> WafTestCode.runnerClass(target.packageName()), false);

                // the properties hold the user's values: never regenerated, only missing logins are appended
                var config = resources.findChild(WafTestCode.CONFIG_FILE);
                if (config == null) {
                    var file = resources.createChildData(this, WafTestCode.CONFIG_FILE);
                    VfsUtil.saveText(file, WafTestCode.properties(target.controllers()));
                    files.created.add(WafTestCode.CONFIG_FILE);
                } else {
                    var existing = VfsUtil.loadText(config);
                    var missing = WafTestCode.missingLogins(target.controllers(), existing);
                    if (!missing.isEmpty()) {
                        VfsUtil.saveText(config, existing + (existing.endsWith("\n") ? "\n" : "\n\n")
                                + "# -- Added by APIReVue: logins of new roles --\n\n" + missing);
                        files.updated.add(WafTestCode.CONFIG_FILE + " (new logins appended)");
                    }
                }

                var usedNames = new HashSet<String>();
                for (var controller : target.controllers()) {
                    var className = testClassName(controller, usedNames);
                    files.write(dir, className + ".java", old -> code.testClass(target.packageName(), className, controller), false);
                }
            });
        } catch (IOException e) {
            notify("Could not generate the WAF training tests: " + e.getMessage(), NotificationType.ERROR);
            return;
        }

        if (firstFile[0] != null) FileEditorManager.getInstance(project).openFile(firstFile[0], true);

        var message = new StringBuilder("<b>WAF training tests</b> (" + target.moduleName() + ", package "
                + (target.packageName().isEmpty() ? "default" : target.packageName()) + ")<br/>");
        if (!files.created.isEmpty()) message.append("Created: ").append(String.join(", ", files.created)).append("<br/>");
        if (!files.updated.isEmpty()) message.append("Updated: ").append(String.join(", ", files.updated)).append("<br/>");
        if (!files.skipped.isEmpty()) message.append("Kept existing: ").append(String.join(", ", files.skipped)).append("<br/>");
        message.append("Next: set BASE_URL in ").append(WafTestCode.BASE_CLASS)
                .append(", fill the logins in ").append(WafTestCode.CONFIG_FILE).append(".");
        message.append(" Run everything at once: ").append(WafTestCode.RUNNER_CLASS).append(".main().");
        if (!target.junitAvailable()) {
            message.append("<br/><b>JUnit 5/6 is not on the test classpath</b> — add org.junit.jupiter:junit-jupiter (scope test).");
        }
        if (!target.launcherAvailable()) {
            message.append("<br/><b>").append(WafTestCode.RUNNER_CLASS)
                    .append(" needs org.junit.platform:junit-platform-launcher</b> (scope test).");
        }
        boolean complete = target.junitAvailable() && target.launcherAvailable();
        notify(message.toString(), complete ? NotificationType.INFORMATION : NotificationType.WARNING);
    }

    /** UserController → UserControllerWafTest (unique within the package). */
    private static String testClassName(Backend.Controller controller, Set<String> used) {
        var base = controller.name() + "WafTest";
        var name = base;
        for (int i = 2; !used.add(name); i++) name = base + i;
        return name;
    }

    /**
     * Existing generated files → ask once whether to update them (test classes, runner, base class).
     * Only files carrying the "Generated by APIReVue" marker are ever overwritten.
     */
    private boolean update(String packageDir) {
        var dir = LocalFileSystem.getInstance().refreshAndFindFileByPath(packageDir);
        if (dir == null) return false;
        long generated = Arrays.stream(dir.getChildren())
                .filter(f -> "java".equals(f.getExtension()) && isGenerated(load(f)))
                .count();
        if (generated == 0) return false;
        return Messages.showYesNoDialog(project,
                generated + " generated WAF training file(s) already exist in " + packageDir + ".\n\n"
                        + "Update them to the current controllers and APIReVue version?\n"
                        + "  - test classes and " + WafTestCode.RUNNER_CLASS + " are regenerated\n"
                        + "  - " + WafTestCode.BASE_CLASS + " is updated, BASE_URL is kept, the previous version is saved as "
                        + WafTestCode.BASE_CLASS + ".java.bak\n"
                        + "  - " + WafTestCode.CONFIG_FILE + " keeps your values, only logins of new roles are appended\n\n"
                        + "Files without the \"Generated by APIReVue\" marker are never touched.",
                "Update WAF Training Tests", "Update", "Keep Existing", Messages.getQuestionIcon()) == Messages.YES;
    }

    private static boolean isGenerated(String text) {
        return text != null && text.contains("Generated by APIReVue");
    }

    private static String load(VirtualFile file) {
        try {
            return VfsUtil.loadText(file);
        } catch (IOException e) {
            return null;
        }
    }

    private interface Content {
        String get(String previous) throws IOException;
    }

    /** Creates missing files; overwrites generated ones only if the user chose to update. */
    private final class GeneratedFiles {
        final boolean update;
        final List<String> created = new ArrayList<>();
        final List<String> updated = new ArrayList<>();
        final List<String> skipped = new ArrayList<>();

        GeneratedFiles(boolean update) {
            this.update = update;
        }

        VirtualFile write(VirtualFile dir, String fileName, Content content, boolean backup) throws IOException {
            var existing = dir.findChild(fileName);
            if (existing == null) {
                var file = dir.createChildData(WafTestGenerator.this, fileName);
                VfsUtil.saveText(file, content.get(null));
                created.add(fileName);
                return file;
            }
            var previous = VfsUtil.loadText(existing);
            if (!update || !isGenerated(previous)) {
                skipped.add(fileName);
                return existing;
            }
            var next = content.get(previous);
            if (next.equals(previous)) return existing;
            if (backup) {
                var bak = dir.findChild(fileName + ".bak");
                if (bak == null) bak = dir.createChildData(WafTestGenerator.this, fileName + ".bak");
                VfsUtil.saveText(bak, previous);
            }
            VfsUtil.saveText(existing, next);
            updated.add(fileName + (backup ? " (previous: " + fileName + ".bak)" : ""));
            return existing;
        }
    }

    private static VirtualFile mkdirs(String path) throws IOException {
        var dir = VfsUtil.createDirectoryIfMissing(path);
        if (dir == null) throw new IOException("Cannot create " + path);
        return dir;
    }

    private void notify(String message, NotificationType type) {
        NotificationGroupManager.getInstance().getNotificationGroup("APIReVue")
                .createNotification(message, type)
                .notify(project);
    }
}
