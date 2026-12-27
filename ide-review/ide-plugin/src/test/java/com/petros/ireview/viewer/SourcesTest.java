package com.petros.ireview.viewer;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the two sources read: git's answers, and the items push.py writes. */
class SourcesTest {
    private static void git(Path repo, String... args) throws Exception {
        String[] cmd = new String[args.length + 7];
        System.arraycopy(new String[]{"git", "-C", repo.toString(), "-c", "user.name=t", "-c", "user.email=t@example.com"}, 0, cmd, 0, 7);
        System.arraycopy(args, 0, cmd, 7, args.length);
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        assertEquals(0, p.waitFor());
    }

    @Test void gitListsEveryKindOfChangeAndReadsTheBaseWithoutTheIndex(@TempDir Path repo) throws Exception {
        git(repo, "init", "-q");
        Files.writeString(repo.resolve("Shop.java"), "a\nb\n");
        Files.writeString(repo.resolve("Old.java"), "same\n".repeat(20));
        Files.writeString(repo.resolve("gone.txt"), "bye\n");
        git(repo, "add", "-A");
        git(repo, "commit", "-qm", "one");
        Files.writeString(repo.resolve("Shop.java"), "a\nB\n");
        Files.move(repo.resolve("Old.java"), repo.resolve("Näme with space.java"));
        Files.delete(repo.resolve("gone.txt"));
        git(repo, "add", "-A");
        byte[] index = Files.readAllBytes(repo.resolve(".git/index"));
        GitCli cli = new GitCli(repo);
        List<String[]> rows = GitCli.nameStatus(cli.run("diff", "-z", "-M", "--name-status", "HEAD", "--"));
        assertArrayEquals(new String[]{"R", "Old.java", "Näme with space.java"}, rows.get(0));
        assertArrayEquals(new String[]{"M", "Shop.java", "Shop.java"}, rows.get(1));
        assertArrayEquals(new String[]{"D", "gone.txt", "gone.txt"}, rows.get(2));
        Map<String, byte[]> shown = cli.show("HEAD", List.of("Shop.java", "missing.txt", "gone.txt"));
        assertEquals("a\nb\n", new String(shown.get("Shop.java"), StandardCharsets.UTF_8));
        assertEquals("bye\n", new String(shown.get("gone.txt"), StandardCharsets.UTF_8));
        assertFalse(shown.containsKey("missing.txt"));
        assertArrayEquals(index, Files.readAllBytes(repo.resolve(".git/index")), "reading a diff must not write the index");
    }

    @Test void onlyFilesThatChangedAreAnnounced() {
        DiffFile a = new DiffFile("a", "a", "a", DiffFile.Status.MODIFIED, "", 1, 1, false, false);
        DiffFile b = new DiffFile("b", "b", "b", DiffFile.Status.ADDED, "", 2, 0, false, false);
        DiffFile b2 = new DiffFile("b", "b", "b", DiffFile.Status.ADDED, "", 3, 0, false, false);
        DiffFile c = new DiffFile("c", "c", "c", DiffFile.Status.DELETED, "", 0, 4, false, false);
        assertEquals(List.of("b", "c"), GitDiffSource.changedPaths(List.of(a, b), List.of(a, b2, c)));
        assertEquals(List.of("b"), GitDiffSource.changedPaths(List.of(a, b), List.of(a)));
        assertEquals(List.of(), GitDiffSource.changedPaths(List.of(a), List.of(a)));
    }

    @Test void theSessionsFilesAreReadAsPushWritesThem() {
        List<DiffFile> files = WebDiffSource.parseFiles(JsonParser.parseString("""
            {"files": [{"path": "src/A.java", "old": "src/Old.java", "status": "R", "kind": "class", "add": 3, "gone": 1, "id": "file:0", "quiet": false},
                       {"path": "B.java", "old": "B.java", "status": "M", "kind": "class", "add": 0, "gone": 0, "id": "file:1", "quiet": true}]}
            """).getAsJsonObject());
        assertEquals(new DiffFile("file:0", "src/A.java", "src/Old.java", DiffFile.Status.RENAMED, "class", 3, 1, false, false), files.get(0));
        assertTrue(files.get(1).quiet());
        assertEquals(List.of(new Hunk(5, 0, 6, 2)), WebDiffSource.hunks(JsonParser.parseString("[[5,0,6,2]]").getAsJsonArray()));
    }

    @Test void whatCannotBeShownAsTextIsNot() {
        assertNull(Texts.of(new byte[]{'a', 0, 'b'}));
        assertNull(Texts.of(new byte[Texts.MAX_TEXT + 1]));
        assertEquals("a\nb\n", Texts.of("a\r\nb\r\n".getBytes(StandardCharsets.UTF_8)));
        assertEquals("a\n", Texts.of("\uFEFFa\n".getBytes(StandardCharsets.UTF_8)), "the IDE's document has no byte order mark either");
        assertEquals("record", Texts.kind("A.java", "// a class\npublic record A("));
        assertEquals("annotation", Texts.kind("A.java", "public @interface A {"));
        assertEquals("python", Texts.kind("a.py", ""));
    }

    @Test void aSessionNewerThanTheRememberedChoiceIsShownFirst() {
        var older = new WebDiffSessionClient.SessionInfo("261227-090000-a", "older");
        var newer = new WebDiffSessionClient.SessionInfo("261227-100000-b", "newer");
        // Git was chosen while "older" was the newest session: it stays until another session starts.
        assertEquals("git:head", Sources.first(List.of(older), "git:head", older.sid()).key());
        assertEquals("session:" + newer.sid(), Sources.first(List.of(newer, older), "git:head", older.sid()).key());
        assertEquals("session:" + older.sid(), Sources.first(List.of(newer, older), "session:" + older.sid(), newer.sid()).key());
        assertEquals("git:fork", Sources.first(List.of(), "", "").key());
        assertEquals("session:" + newer.sid(), Sources.first(List.of(newer), "session:gone", newer.sid()).key());
    }
}
