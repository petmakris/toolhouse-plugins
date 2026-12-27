package com.petros.ireview.harness;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.ProjectActivity;
import com.intellij.util.concurrency.AppExecutorUtil;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;

/** Runs the script named by {@code -Direview.harness.script} once the project is open. Nothing without it. */
public final class HarnessStart implements ProjectActivity {
    @Override public @Nullable Object execute(@NotNull Project project, @NotNull Continuation<? super Unit> c) {
        String script = System.getProperty("ireview.harness.script");
        if (script != null && !script.isBlank()) {
            Path out = Path.of(System.getProperty("ireview.harness.out", System.getProperty("java.io.tmpdir") + "/viewer-harness"));
            AppExecutorUtil.getAppExecutorService().execute(() -> new Harness(project, Path.of(script), out).run());
        }
        return Unit.INSTANCE;
    }
}
