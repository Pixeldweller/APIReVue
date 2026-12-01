package com.pixeldweller.apirevue.settings;

import com.intellij.openapi.components.*;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

@Service(Service.Level.PROJECT)
@State(name = "ApiReVueSettings", storages = @Storage("apirevue.xml"))
public final class ApiReVueSettings implements PersistentStateComponent<ApiReVueSettings.State> {

    public static final class State {
        /** Absolute or project-relative; empty = auto-detect. */
        public String frontendPath = "";
        /** AuthController → Auth + suffix; comma-separated list, e.g. "Service, Api" */
        public String serviceSuffix = "Service";
        /** Extra prefix the frontend calls are mounted under (in addition to detected axios baseURLs). */
        public String apiPrefix = "";
        /** Relative to the frontend root; used when no existing services / models are found. */
        public String servicesDir = "src/services";
        public String modelsDir = "src/models";
        /**
         * Folders / files the frontend scan skips, comma-separated: a name ("assets"), a path relative to the frontend
         * ("src/legacy"), a glob ("**&#47;static/assets", "**&#47;*.min.js") or an absolute path.
         */
        public String excludedFolders = "";

        public List<String> excludedFolderList() {
            return Arrays.stream(Objects.requireNonNullElse(excludedFolders, "").split("[,;\\n]"))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .distinct()
                    .toList();
        }

        public void addExcludedFolder(String entry) {
            var list = new ArrayList<>(excludedFolderList());
            var trimmed = entry.trim();
            if (!trimmed.isEmpty() && !list.contains(trimmed)) list.add(trimmed);
            excludedFolders = String.join(", ", list);
        }

        /** Package of the generated WAF training tests; empty = common controller package + ".waf". */
        public String wafTestPackage = "";
        /**
         * Controllers (qualified names) that may be consumed by several frontend services; they are still only green
         * if the correctly named service exists and calls the controller. Toggled via the tree's context menu.
         */
        public List<String> multiServiceControllers = new ArrayList<>();

        public boolean allowsMultipleServices(String controllerQualifiedName) {
            return multiServiceControllers != null && multiServiceControllers.contains(controllerQualifiedName);
        }

        public void setMultipleServicesAllowed(String controllerQualifiedName, boolean allowed) {
            if (multiServiceControllers == null) multiServiceControllers = new ArrayList<>();
            multiServiceControllers.remove(controllerQualifiedName);
            if (allowed) {
                multiServiceControllers.add(controllerQualifiedName);
                multiServiceControllers.sort(null);
            }
        }

        /** "Service, Api" → [Service, Api]; any of them is accepted, the first one is used for generated services. */
        public List<String> serviceSuffixes() {
            var suffixes = Arrays.stream(Objects.requireNonNullElse(serviceSuffix, "").split("[,;]"))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .distinct()
                    .toList();
            return suffixes.isEmpty() ? List.of("") : suffixes;
        }

        public String primaryServiceSuffix() {
            return serviceSuffixes().getFirst();
        }
    }

    private State state = new State();

    public static ApiReVueSettings getInstance(Project project) {
        return project.getService(ApiReVueSettings.class);
    }

    @Override
    public @NotNull State getState() {
        return state;
    }

    @Override
    public void loadState(@NotNull State state) {
        this.state = state;
    }
}
