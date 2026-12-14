package com.abstractprogrammer.nullnotion.model;

import com.intellij.openapi.vfs.VirtualFile;

import java.util.List;

public record AnnotationPreview(String database, List<FileChange> files) {
    public record FileChange(VirtualFile file, String label, String before, String after, int added, List<String> details) {
        public boolean hasChanges() {
            return added > 0 && !before.equals(after);
        }
    }
}
