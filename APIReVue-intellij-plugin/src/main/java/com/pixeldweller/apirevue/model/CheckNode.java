package com.pixeldweller.apirevue.model;

import java.util.ArrayList;
import java.util.List;

/** One line of the contract report tree. */
public final class CheckNode {

    public enum Kind { CONTROLLER, SERVICE, ENDPOINT, CALL, DTO, FIELD, INFO }

    private final Kind kind;
    private final String title;
    private final String detail;
    private Status status;
    private NavTarget backend;
    private NavTarget frontend;
    private GenerateRequest generate;
    private String controller; // qualified name of the controller this node belongs to (controller + service node)
    private final List<CheckNode> children = new ArrayList<>();

    public CheckNode(Kind kind, String title, Status status, String detail) {
        this.kind = kind;
        this.title = title;
        this.status = status;
        this.detail = detail;
    }

    public Kind kind() { return kind; }
    public String title() { return title; }
    public String detail() { return detail; }
    public Status status() { return status; }
    public NavTarget backend() { return backend; }
    public NavTarget frontend() { return frontend; }
    public GenerateRequest generate() { return generate; }
    public List<CheckNode> children() { return children; }

    public CheckNode backend(NavTarget target) { this.backend = target; return this; }
    public CheckNode frontend(NavTarget target) { this.frontend = target; return this; }
    public CheckNode generate(GenerateRequest request) { this.generate = request; return this; }
    public String controller() { return controller; }
    public CheckNode controller(String qualifiedName) { this.controller = qualifiedName; return this; }

    public CheckNode add(CheckNode child) {
        children.add(child);
        return child;
    }

    /** Propagates the worst child status upwards and returns the resulting status. */
    public Status aggregate() {
        for (var child : children) status = status.worst(child.aggregate());
        return status;
    }
}
