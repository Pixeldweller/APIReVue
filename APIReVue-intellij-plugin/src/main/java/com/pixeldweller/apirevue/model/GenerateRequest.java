package com.pixeldweller.apirevue.model;

/** Something missing in the frontend that APIReVue can pre-generate. */
public sealed interface GenerateRequest {

    record ServiceFor(Backend.Controller controller, String serviceName) implements GenerateRequest {}

    record ModelFor(Backend.Dto dto) implements GenerateRequest {}

    /** {@code target} is the service the method belongs into, or null if there is none yet. */
    record MethodFor(Backend.Controller controller, Backend.Endpoint endpoint,
                     Frontend.Service target) implements GenerateRequest {}
}
