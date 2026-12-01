package com.pixeldweller.apirevue.frontend;

import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;

import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Objects;

/** Finds the Vue.js frontend: configured folder, or a Vue project next to the backend. */
public final class FrontendLocator {

    private FrontendLocator() {}

    public static VirtualFile locate(Project project, String configuredPath) {
        var fs = LocalFileSystem.getInstance();
        var basePath = project.getBasePath();

        if (configuredPath != null && !configuredPath.isBlank()) {
            var path = Path.of(configuredPath.trim());
            if (!path.isAbsolute() && basePath != null) path = Path.of(basePath).resolve(path);
            return fs.findFileByNioFile(path.normalize());
        }

        // search the project root and the level of every backend module (its parent folder)
        var searchDirs = new LinkedHashSet<VirtualFile>();
        if (basePath != null) searchDirs.add(fs.findFileByPath(basePath));
        for (var module : ModuleManager.getInstance(project).getModules()) {
            for (var contentRoot : ModuleRootManager.getInstance(module).getContentRoots()) {
                searchDirs.add(contentRoot);
                searchDirs.add(contentRoot.getParent());
            }
        }
        searchDirs.remove(null);

        for (var dir : searchDirs) {
            if (isVueProject(dir)) return dir;
        }
        for (var dir : searchDirs) {
            for (var child : dir.getChildren()) {
                if (child.isDirectory() && !child.getName().equals("node_modules") && isVueProject(child)) return child;
            }
        }
        return null;
    }

    private static boolean isVueProject(VirtualFile dir) {
        var packageJson = dir.findChild("package.json");
        return packageJson != null
                && Objects.requireNonNullElse(FrontendScanner.load(packageJson), "").contains("\"vue\"");
    }
}
