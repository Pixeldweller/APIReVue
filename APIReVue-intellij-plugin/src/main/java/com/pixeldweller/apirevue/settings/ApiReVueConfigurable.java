package com.pixeldweller.apirevue.settings;

import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.UIUtil;

import javax.swing.*;
import java.util.Objects;

public final class ApiReVueConfigurable implements Configurable {

    private final Project project;
    private TextFieldWithBrowseButton frontendPath;
    private JBTextField excludedFolders;
    private JBTextField serviceSuffix;
    private JBTextField apiPrefix;
    private JBTextField servicesDir;
    private JBTextField modelsDir;
    private JBTextField wafTestPackage;

    public ApiReVueConfigurable(Project project) {
        this.project = project;
    }

    @Override
    public String getDisplayName() {
        return "APIReVue";
    }

    @Override
    public JComponent createComponent() {
        frontendPath = new TextFieldWithBrowseButton();
        frontendPath.addBrowseFolderListener(project,
                FileChooserDescriptorFactory.createSingleFolderDescriptor().withTitle("Vue.js Frontend Folder"));
        excludedFolders = new JBTextField();
        serviceSuffix = new JBTextField();
        apiPrefix = new JBTextField();
        servicesDir = new JBTextField();
        modelsDir = new JBTextField();
        wafTestPackage = new JBTextField();

        return FormBuilder.createFormBuilder()
                .addLabeledComponent("Frontend folder:", frontendPath)
                .addComponentToRightColumn(hint("Empty = auto-detect a Vue project (package.json with \"vue\") next to the backend."))
                .addLabeledComponent("Excluded folders:", excludedFolders)
                .addComponentToRightColumn(hint("Comma-separated: a folder name (assets), a path relative to the frontend "
                        + "(src/legacy), a glob (**/static/assets, **/*.min.js) or an absolute path. Minified files are skipped anyway."))
                .addLabeledComponent("Service name suffixes:", serviceSuffix)
                .addComponentToRightColumn(hint("Comma-separated, e.g. \"Service, Api\": AuthController is expected to be consumed "
                        + "by AuthService or AuthApi. The first suffix is used for generated services."))
                .addLabeledComponent("API path prefix:", apiPrefix)
                .addComponentToRightColumn(hint("Optional, e.g. /api — axios baseURLs are detected automatically."))
                .addLabeledComponent("Services folder:", servicesDir)
                .addLabeledComponent("Models folder:", modelsDir)
                .addComponentToRightColumn(hint("Relative to the frontend folder; used for generated files if none exist yet."))
                .addLabeledComponent("WAF test package:", wafTestPackage)
                .addComponentToRightColumn(hint("Package of the generated WAF training tests; empty = common controller package + \".waf\"."))
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
    }

    private static JBLabel hint(String text) {
        return new JBLabel(text, UIUtil.ComponentStyle.SMALL, UIUtil.FontColor.BRIGHTER);
    }

    @Override
    public boolean isModified() {
        var s = state();
        return !Objects.equals(frontendPath.getText().trim(), s.frontendPath)
                || !Objects.equals(excludedFolders.getText().trim(), s.excludedFolders)
                || !Objects.equals(serviceSuffix.getText().trim(), s.serviceSuffix)
                || !Objects.equals(apiPrefix.getText().trim(), s.apiPrefix)
                || !Objects.equals(servicesDir.getText().trim(), s.servicesDir)
                || !Objects.equals(modelsDir.getText().trim(), s.modelsDir)
                || !Objects.equals(wafTestPackage.getText().trim(), s.wafTestPackage);
    }

    @Override
    public void apply() {
        var s = state();
        s.frontendPath = frontendPath.getText().trim();
        s.excludedFolders = excludedFolders.getText().trim();
        s.serviceSuffix = serviceSuffix.getText().trim();
        s.apiPrefix = apiPrefix.getText().trim();
        s.servicesDir = servicesDir.getText().trim();
        s.modelsDir = modelsDir.getText().trim();
        s.wafTestPackage = wafTestPackage.getText().trim();
    }

    @Override
    public void reset() {
        var s = state();
        frontendPath.setText(s.frontendPath);
        excludedFolders.setText(s.excludedFolders);
        serviceSuffix.setText(s.serviceSuffix);
        apiPrefix.setText(s.apiPrefix);
        servicesDir.setText(s.servicesDir);
        modelsDir.setText(s.modelsDir);
        wafTestPackage.setText(s.wafTestPackage);
    }

    private ApiReVueSettings.State state() {
        return ApiReVueSettings.getInstance(project).getState();
    }
}
