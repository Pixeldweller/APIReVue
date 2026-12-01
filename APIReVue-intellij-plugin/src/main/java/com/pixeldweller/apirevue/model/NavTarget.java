package com.pixeldweller.apirevue.model;

import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.pom.Navigatable;
import com.intellij.psi.PsiElement;
import com.intellij.psi.SmartPsiElementPointer;

@FunctionalInterface
public interface NavTarget {

    void navigate(Project project);

    static NavTarget psi(SmartPsiElementPointer<? extends PsiElement> pointer) {
        if (pointer == null) return null;
        return project -> {
            if (pointer.getElement() instanceof Navigatable n && n.canNavigate()) n.navigate(true);
        };
    }

    static NavTarget file(VirtualFile file, int offset) {
        if (file == null) return null;
        return new FileTarget(file, offset);
    }

    /** Navigation into a frontend file; keeps the file so actions like "Exclude Folder from Scan" can use it. */
    record FileTarget(VirtualFile file, int offset) implements NavTarget {
        @Override
        public void navigate(Project project) {
            new OpenFileDescriptor(project, file, offset).navigate(true);
        }
    }
}
