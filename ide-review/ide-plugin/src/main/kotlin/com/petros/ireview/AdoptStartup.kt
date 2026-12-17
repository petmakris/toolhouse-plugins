package com.petros.ireview

import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

/** Starts Adopt mode with the project, so an adoption shows in the files before its tool window is opened. */
class AdoptStartup : ProjectActivity {
    override suspend fun execute(project: Project) {
        AdoptService.get(project)
    }
}
