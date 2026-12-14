package com.abstractprogrammer.nullnotion.actions;

import com.abstractprogrammer.nullnotion.util.AnnotationHelper;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class ProcessNullNotionAction extends AnAction {
    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        boolean enabled;
        try {
            enabled = ReadAction.compute(() -> selectedEntities(event).findAny().isPresent());
        } catch (IndexNotReadyException ignored) {
            enabled = false;
        }
        event.getPresentation().setEnabledAndVisible(enabled);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        Project project = event.getProject();
        if (project == null) {
            return;
        }

        List<SmartPsiElementPointer<PsiClass>> entities;
        try {
            entities = ReadAction.compute(() -> selectedEntities(event)
                    .map(SmartPointerManager::createPointer)
                    .collect(Collectors.toList()));
        } catch (IndexNotReadyException ignored) {
            return;
        }
        if (!entities.isEmpty()) {
            AnnotationHelper.processAnnotations(project, entities);
        }
    }

    private static Stream<PsiClass> selectedEntities(AnActionEvent event) {
        Project project = event.getProject();
        if (project == null || DumbService.isDumb(project)) {
            return Stream.empty();
        }

        VirtualFile[] files = event.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY);
        if (files == null || files.length == 0) {
            VirtualFile file = event.getData(CommonDataKeys.VIRTUAL_FILE);
            files = file == null ? VirtualFile.EMPTY_ARRAY : new VirtualFile[]{file};
        }

        PsiManager psiManager = PsiManager.getInstance(project);
        return Arrays.stream(files)
                .filter(Objects::nonNull)
                .filter(file -> file.isValid() && !file.isDirectory() && "java".equals(file.getExtension()))
                .distinct()
                .map(psiManager::findFile)
                .map(ProcessNullNotionAction::findEntity)
                .filter(Objects::nonNull);
    }

    @Nullable
    private static PsiClass findEntity(PsiFile file) {
        if (file instanceof PsiJavaFile) {
            for (PsiClass psiClass : ((PsiJavaFile) file).getClasses()) {
                if (AnnotationHelper.isEntity(psiClass)) {
                    return psiClass;
                }
            }
        }
        return null;
    }
}
