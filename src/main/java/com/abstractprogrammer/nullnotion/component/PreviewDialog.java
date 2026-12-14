package com.abstractprogrammer.nullnotion.component;

import com.abstractprogrammer.nullnotion.model.AnnotationPreview;
import com.abstractprogrammer.nullnotion.model.AnnotationPreview.FileChange;
import com.intellij.diff.DiffContentFactory;
import com.intellij.diff.DiffManager;
import com.intellij.diff.DiffRequestPanel;
import com.intellij.diff.requests.SimpleDiffRequest;
import com.intellij.diff.util.DiffUserDataKeys;
import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Splitter;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

public final class PreviewDialog extends DialogWrapper {
    private final Project project;
    private final AnnotationPreview preview;
    private final Function<List<FileChange>, String> apply;
    private final FileTable model;
    private JBTable table;

    public PreviewDialog(Project project, AnnotationPreview preview, Function<List<FileChange>, String> apply) {
        super(project);
        this.project = project;
        this.preview = preview;
        this.apply = apply;
        model = new FileTable(preview.files());
        setTitle("Preview Nullability Changes");
        setOKButtonText("Apply Selected");
        setCancelButtonText("Close");
        init();
        setOKActionEnabled(!model.selected().isEmpty());
    }

    @Override
    protected String getDimensionServiceKey() {
        return "NullNotion.Preview";
    }

    @Override
    protected JComponent createCenterPanel() {
        table = new JBTable(model) {
            @Override
            public String getToolTipText(MouseEvent event) {
                int row = rowAtPoint(event.getPoint());
                return row < 0 ? null : preview.files().get(convertRowIndexToModel(row)).label();
            }
        };
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getAccessibleContext().setAccessibleName("Files checked for nullability changes");
        table.getColumnModel().getColumn(0).setMaxWidth(JBUI.scale(65));
        table.getColumnModel().getColumn(2).setPreferredWidth(JBUI.scale(95));
        table.getColumnModel().getColumn(2).setMaxWidth(JBUI.scale(110));

        DiffRequestPanel diff = DiffManager.getInstance().createRequestPanel(project, getDisposable(), getWindow());
        JBList<String> details = new JBList<>();
        details.getEmptyText().setText("No details for this file");
        details.getAccessibleContext().setAccessibleName("Mapping results for the selected file");
        JBScrollPane detailScroll = new JBScrollPane(details);
        detailScroll.setPreferredSize(JBUI.size(420, 130));
        JPanel mapping = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        mapping.add(new JBLabel("Mapping Details"), BorderLayout.NORTH);
        mapping.add(detailScroll, BorderLayout.CENTER);

        JPanel review = new JPanel(new BorderLayout(JBUI.scale(6), JBUI.scale(6)));
        review.add(diff.getComponent(), BorderLayout.CENTER);
        review.add(mapping, BorderLayout.SOUTH);
        table.getSelectionModel().addListSelectionListener(event -> {
            int row = table.getSelectedRow();
            if (event.getValueIsAdjusting() || row < 0) {
                return;
            }
            FileChange file = preview.files().get(table.convertRowIndexToModel(row));
            details.setListData(file.details().toArray(String[]::new));
            DiffContentFactory factory = DiffContentFactory.getInstance();
            SimpleDiffRequest request = new SimpleDiffRequest(file.file().getName(),
                    factory.create(project, file.before(), JavaFileType.INSTANCE),
                    factory.create(project, file.after(), JavaFileType.INSTANCE), "Current source", "Proposed source");
            request.putUserData(DiffUserDataKeys.FORCE_READ_ONLY, true);
            diff.setRequest(request);
        });

        Splitter split = new Splitter(false, 0.29f, 0.20f, 0.55f);
        split.setFirstComponent(new JBScrollPane(table));
        split.setSecondComponent(review);

        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        JBLabel target = new JBLabel(preview.database());
        target.setToolTipText(preview.database());
        panel.add(target, BorderLayout.NORTH);
        panel.add(split, BorderLayout.CENTER);
        panel.setPreferredSize(JBUI.size(980, 600));
        if (!preview.files().isEmpty()) {
            table.setRowSelectionInterval(0, 0);
        }
        return panel;
    }

    @Override
    public JComponent getPreferredFocusedComponent() {
        return table;
    }

    @Override
    protected void doOKAction() {
        List<FileChange> selected = model.selected();
        if (selected.isEmpty()) {
            return;
        }
        String error = apply.apply(selected);
        if (error == null) {
            super.doOKAction();
        } else {
            setErrorText(error);
        }
    }

    private final class FileTable extends AbstractTableModel {
        private final List<FileChange> files;
        private final boolean[] checked;

        private FileTable(List<FileChange> files) {
            this.files = files;
            checked = new boolean[files.size()];
            for (int index = 0; index < checked.length; index++) {
                checked[index] = files.get(index).hasChanges();
            }
        }

        List<FileChange> selected() {
            List<FileChange> selected = new ArrayList<>();
            for (int index = 0; index < checked.length; index++) {
                if (checked[index]) {
                    selected.add(files.get(index));
                }
            }
            return selected;
        }

        @Override
        public int getRowCount() {
            return files.size();
        }

        @Override
        public int getColumnCount() {
            return 3;
        }

        @Override
        public String getColumnName(int column) {
            return switch (column) {
                case 0 -> "Apply";
                case 1 -> "Java file";
                default -> "Proposed";
            };
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return column == 0 ? Boolean.class : String.class;
        }

        @Override
        public Object getValueAt(int row, int column) {
            FileChange file = files.get(row);
            return switch (column) {
                case 0 -> checked[row];
                case 1 -> file.file().getName();
                default -> file.hasChanges() ? "+" + file.added() : "No changes";
            };
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == 0 && files.get(row).hasChanges();
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            checked[row] = Boolean.TRUE.equals(value);
            fireTableCellUpdated(row, column);
            setOKActionEnabled(!selected().isEmpty());
        }
    }
}
