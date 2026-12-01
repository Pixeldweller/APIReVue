package com.pixeldweller.apirevue.contract;

import com.intellij.openapi.project.Project;
import com.pixeldweller.apirevue.backend.SpringControllerScanner;
import com.pixeldweller.apirevue.frontend.FrontendLocator;
import com.pixeldweller.apirevue.frontend.FrontendScanner;
import com.pixeldweller.apirevue.frontend.ScanExclusions;
import com.pixeldweller.apirevue.model.Backend;
import com.pixeldweller.apirevue.model.CheckNode;
import com.pixeldweller.apirevue.model.Frontend;
import com.pixeldweller.apirevue.settings.ApiReVueSettings;

import java.util.List;

public final class ApiReVueScanner {

    /** {@code frontend} is null if no Vue project was found. */
    public record Result(List<Backend.Controller> controllers, Frontend.Index frontend,
                         List<CheckNode> nodes, String summary) {}

    private ApiReVueScanner() {}

    /** Must run inside a read action in smart mode. */
    public static Result scan(Project project) {
        var settings = ApiReVueSettings.getInstance(project).getState();
        var controllers = new SpringControllerScanner(project).scan();
        var root = FrontendLocator.locate(project, settings.frontendPath);
        var frontend = root == null ? null : new FrontendScanner(root, new ScanExclusions(settings.excludedFolderList())).scan();
        var nodes = new ContractChecker(settings, frontend).check(controllers);
        return new Result(controllers, frontend, nodes, ContractChecker.summary(controllers, nodes));
    }
}
