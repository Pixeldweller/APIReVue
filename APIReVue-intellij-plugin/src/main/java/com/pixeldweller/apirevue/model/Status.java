package com.pixeldweller.apirevue.model;

import com.intellij.icons.AllIcons;

import javax.swing.*;

public enum Status {
    INFO(0, AllIcons.General.Information),
    OK(1, AllIcons.General.InspectionsOK),
    DEVIATION(2, AllIcons.General.Warning),
    MISSING(3, AllIcons.General.Error);

    private final int severity;
    private final Icon icon;

    Status(int severity, Icon icon) {
        this.severity = severity;
        this.icon = icon;
    }

    public Icon icon() { return icon; }

    public Status worst(Status other) {
        return other != null && other.severity > severity ? other : this;
    }

    public boolean isProblem() { return this == DEVIATION || this == MISSING; }
}
