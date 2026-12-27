package com.petros.ireview.viewer;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import org.jetbrains.annotations.NotNull;

/** Keeps {@link ViewerMemory} with the IDE's own settings, so the viewer finds it again after a restart. */
@Service(Service.Level.APP)
@State(name = "IdeReviewDiffViewer", storages = @Storage(value = "ide-review-diff-viewer.xml", roamingType = com.intellij.openapi.components.RoamingType.DISABLED))
public final class ViewerStore implements PersistentStateComponent<ViewerStore.Saved> {

    /** The memory as one text: the IDE's serializer then sees one string field and nothing nested. */
    public static final class Saved {
        public String json = "";
    }

    private ViewerMemory memory = new ViewerMemory();

    public static ViewerStore get() {
        return ApplicationManager.getApplication().getService(ViewerStore.class);
    }

    public ViewerMemory memory() {
        return memory;
    }

    @Override public Saved getState() {
        Saved s = new Saved();
        // The IDE may save from another thread while the viewer changes the memory: read again until it holds still.
        for (int i = 0; ; i++) {
            try {
                s.json = memory.json();
                return s;
            } catch (java.util.ConcurrentModificationException e) {
                if (i == 4) throw e;
            }
        }
    }

    @Override public void loadState(@NotNull Saved state) {
        memory = ViewerMemory.of(state.json);
    }

}
