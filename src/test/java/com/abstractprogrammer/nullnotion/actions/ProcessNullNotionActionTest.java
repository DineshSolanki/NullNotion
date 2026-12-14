package com.abstractprogrammer.nullnotion.actions;

import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

public class ProcessNullNotionActionTest extends LightJavaCodeInsightFixtureTestCase {
    private final ProcessNullNotionAction action = new ProcessNullNotionAction();

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        myFixture.addClass("package javax.persistence; public @interface Entity {}");
    }

    public void testMixedProjectSelectionIncludesPackagePrivateEntity() {
        VirtualFile textFile = addFile("notes.txt", "Notes");
        VirtualFile ordinaryClass = addFile("Ordinary.java", "class Ordinary {}");
        VirtualFile entity = addFile("StoredEntity.java", "import javax.persistence.Entity; @Entity class StoredEntity {}");

        assertTrue(presentationEnabled(null, textFile, ordinaryClass, entity));
        assertFalse(presentationEnabled(null, textFile, ordinaryClass));
    }

    public void testEditorSelectionWorksWithoutFileArray() {
        VirtualFile entity = addFile("StoredEntity.java", "@javax.persistence.Entity class StoredEntity {}");
        VirtualFile emptyFile = addFile("Empty.java", "// No class");

        assertTrue(presentationEnabled(entity));
        assertFalse(presentationEnabled(emptyFile));
        assertFalse(presentationEnabled(null));
    }

    private boolean presentationEnabled(VirtualFile editorFile, VirtualFile... selectedFiles) {
        var context = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, getProject());
        if (editorFile != null) {
            context.add(CommonDataKeys.VIRTUAL_FILE, editorFile);
        }
        if (selectedFiles.length > 0) {
            context.add(CommonDataKeys.VIRTUAL_FILE_ARRAY, selectedFiles);
        }
        AnActionEvent event = AnActionEvent.createEvent(action, context.build(), null, "test", ActionUiKind.NONE, null);
        action.update(event);
        return event.getPresentation().isEnabledAndVisible();
    }

    private VirtualFile addFile(String name, String text) {
        return myFixture.addFileToProject(name, text).getVirtualFile();
    }
}
