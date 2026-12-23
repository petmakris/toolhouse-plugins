package com.petros.ireview;

import com.intellij.ide.CopyProvider;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.DataSink;
import com.intellij.openapi.actionSystem.PlatformDataKeys;
import com.intellij.openapi.actionSystem.UiDataProvider;
import com.intellij.openapi.ide.CopyPasteManager;
import org.jetbrains.annotations.NotNull;

import javax.swing.JEditorPane;
import java.awt.datatransfer.StringSelection;

/**
 * A read-only text pane whose selection the IDE's Copy action copies. The IDE
 * takes the copy key before Swing sees it and asks the focused component for a
 * copy provider; a plain {@link JEditorPane} has none.
 */
class CopyablePane extends JEditorPane implements UiDataProvider, CopyProvider {

    @Override public void uiDataSnapshot(@NotNull DataSink sink) {
        sink.set(PlatformDataKeys.COPY_PROVIDER, this);
    }

    @Override public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override public boolean isCopyEnabled(@NotNull DataContext ctx) {
        String t = getSelectedText();
        return t != null && !t.isEmpty();
    }

    @Override public boolean isCopyVisible(@NotNull DataContext ctx) { return true; }

    @Override public void performCopy(@NotNull DataContext ctx) {
        String t = getSelectedText();
        if (t != null && !t.isEmpty()) {
            CopyPasteManager.getInstance().setContents(new StringSelection(t));
        }
    }
}
