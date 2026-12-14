package com.abstractprogrammer.nullnotion.actions;

import com.abstractprogrammer.nullnotion.util.AnnotationHelper;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.application.ModalityState;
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
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

public class ProcessNullNotionAction extends AnAction {
    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        Project project = event.getProject();
        boolean enabled;
        try {
            enabled = project != null && selectedEntities(project, selectedFiles(event)).findAny().isPresent();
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

        VirtualFile[] files = selectedFiles(event).clone();
        if (files.length == 0) {
            return;
        }
        ReadAction.<List<SmartPsiElementPointer<PsiClass>>>nonBlocking(() -> {
                    try {
                        return selectedEntities(project, files).map(SmartPointerManager::createPointer).toList();
                    } catch (IndexNotReadyException ignored) {
                        return List.of();
                    }
                })
                .expireWith(project)
                .finishOnUiThread(ModalityState.defaultModalityState(), entities -> {
                    if (!entities.isEmpty()) {
                        AnnotationHelper.processAnnotations(project, entities);
                    }
                })
                .submit(AppExecutorUtil.getAppExecutorService());
    }

    private static VirtualFile[] selectedFiles(AnActionEvent event) {
        VirtualFile[] files = event.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY);
        if (files == null || files.length == 0) {
            VirtualFile file = event.getData(CommonDataKeys.VIRTUAL_FILE);
            return file == null ? VirtualFile.EMPTY_ARRAY : new VirtualFile[]{file};
        }
        return files;
    }

    private static Stream<PsiClass> selectedEntities(Project project, VirtualFile[] files) {
        if (DumbService.isDumb(project)) {
            return Stream.empty();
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
