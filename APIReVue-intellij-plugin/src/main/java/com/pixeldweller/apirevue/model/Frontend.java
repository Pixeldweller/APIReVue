package com.pixeldweller.apirevue.model;

import com.intellij.openapi.vfs.VirtualFile;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Vue.js side of the contract, extracted from the frontend sources with lightweight text parsing. */
public final class Frontend {

    private Frontend() {}

    public record Index(VirtualFile root, boolean typescript, boolean hasAxios,
                        List<Service> services, List<Call> calls, Map<String, Model> models,
                        Set<String> baseUrls, HttpClient httpClient) {

        public Model findModel(Backend.Dto dto) {
            for (var name : dto.frontendNameCandidates()) {
                var model = models.get(name);
                if (model != null) return model;
            }
            return null;
        }

        public Service serviceOf(VirtualFile file) {
            for (var service : services) {
                if (service.file().equals(file)) return service;
            }
            return null;
        }
    }

    /** A frontend module that wraps backend calls, e.g. src/services/AuthService.ts → "AuthService". */
    public record Service(String name, VirtualFile file) {}

    /**
     * An HTTP call found in the sources. {@code path} is normalized ({@code {}} for variable segments),
     * {@code receiver} is the client variable (e.g. "api") or null for fetch / config-object calls.
     */
    public record Call(String httpMethod, String path, String receiver, String typeHint,
                       VirtualFile file, int offset, int line) {

        public String location() { return file.getName() + ":" + line; }
    }

    public record Model(String name, VirtualFile file, int offset, List<ModelField> fields, String extendsName) {}

    public record ModelField(String name, String tsType, boolean optional) {}

    /** A shared axios instance ({@code axios.create(...)}) that generated services should import. */
    public record HttpClient(VirtualFile file, String importName, boolean defaultExport, String baseUrl) {}
}
