package com.petros.ireview.viewer;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileTypes.FileTypeManager;

import javax.swing.Icon;

/** The icon the IDE gives a file: the kind of a Java type as its project view has it, else the icon of its file type. */
public final class FileIcons {

    private FileIcons() {}

    public static Icon of(String name, String kind) {
        Icon byKind = switch (kind == null ? "" : kind) {
            case "class" -> AllIcons.Nodes.Class;
            case "interface" -> AllIcons.Nodes.Interface;
            case "record" -> AllIcons.Nodes.Record;
            case "enum" -> AllIcons.Nodes.Enum;
            case "annotation" -> AllIcons.Nodes.Annotationtype;
            default -> null;
        };
        if (byKind != null) return byKind;
        if (ApplicationManager.getApplication() == null) return AllIcons.FileTypes.Text;
        Icon icon = FileTypeManager.getInstance().getFileTypeByFileName(name).getIcon();
        return icon == null ? AllIcons.FileTypes.Text : icon;
    }
}
