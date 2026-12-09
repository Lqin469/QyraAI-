package com.qyra.ai.terminal

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 只覆盖 QyraTerminalModel 里的纯逻辑。
 * QyraTerm 依赖 android.os.Handler，JVM 单测跑不了，放到真机验证。
 */
class QyraTerminalModelTest {

    private val tempRoots = mutableListOf<File>()

    private fun newRoot(): File {
        val dir = Files.createTempDirectory("qyra-term-").toFile()
        tempRoots.add(dir)
        return dir
    }

    @After
    fun tearDown() {
        tempRoots.forEach { it.deleteRecursively() }
        tempRoots.clear()
    }

    @Test
    fun renderCwd_rootIsTilde() {
        val root = newRoot()
        assertEquals("~", QyraTermPaths.renderCwd(root.path, root.path))
    }

    @Test
    fun renderCwd_oneLevel() {
        val root = newRoot()
        assertEquals("~/a", QyraTermPaths.renderCwd(root.path, File(root, "a").path))
    }

    @Test
    fun renderCwd_twoLevels() {
        val root = newRoot()
        assertEquals("~/a/b", QyraTermPaths.renderCwd(root.path, File(File(root, "a"), "b").path))
    }

    @Test
    fun renderCwd_outsideRootStaysAbsolute() {
        val root = newRoot()
        val other = newRoot()
        assertEquals(other.path, QyraTermPaths.renderCwd(root.path, other.path))
    }

    @Test
    fun resolveCd_parentGoesBackToRoot() {
        val root = newRoot()
        val a = File(root, "a").apply { mkdirs() }
        assertEquals(root.canonicalPath, QyraTermPaths.resolveCd(root.path, a.path, ".."))
    }

    @Test
    fun resolveCd_parentFromRootClampsToRoot() {
        val root = newRoot()
        assertEquals(root.canonicalPath, QyraTermPaths.resolveCd(root.path, root.path, ".."))
    }

    @Test
    fun resolveCd_tildeGoesToRoot() {
        val root = newRoot()
        val a = File(root, "a").apply { mkdirs() }
        assertEquals(root.canonicalPath, QyraTermPaths.resolveCd(root.path, a.path, "~"))
    }

    @Test
    fun resolveCd_emptyArgGoesToRoot() {
        val root = newRoot()
        val a = File(root, "a").apply { mkdirs() }
        assertEquals(root.canonicalPath, QyraTermPaths.resolveCd(root.path, a.path, ""))
    }

    @Test
    fun resolveCd_absoluteOutsideRootRejected() {
        val root = newRoot()
        assertNull(QyraTermPaths.resolveCd(root.path, root.path, "/etc"))
    }

    @Test
    fun resolveCd_missingDirectoryRejected() {
        val root = newRoot()
        assertNull(QyraTermPaths.resolveCd(root.path, root.path, "nope"))
    }

    @Test
    fun splitter_keepsIncompleteTail() {
        val splitter = QyraLineSplitter()
        assertEquals(listOf("a"), splitter.push("a\nb"))
        assertEquals("b", splitter.flush())
    }

    @Test
    fun splitter_stripsCarriageReturn() {
        val splitter = QyraLineSplitter()
        assertEquals(listOf("a", "b"), splitter.push("a\r\nb\r\n"))
        assertNull(splitter.flush())
    }

    @Test
    fun splitter_blankLinesAreKept() {
        val splitter = QyraLineSplitter()
        assertEquals(listOf("", ""), splitter.push("\n\n"))
    }

    @Test
    fun splitter_emptyChunkYieldsNothing() {
        val splitter = QyraLineSplitter()
        assertEquals(emptyList<String>(), splitter.push(""))
        assertNull(splitter.flush())
    }

    @Test
    fun sanitize_dropsAnsiCsi() {
        assertEquals("red", sanitizeTermText("\u001B[31mred\u001B[0m"))
    }

    @Test
    fun sanitize_expandsTab() {
        assertEquals("  X", sanitizeTermText("\tX"))
    }

    @Test
    fun sanitize_dropsBell() {
        assertEquals("bell", sanitizeTermText("\u0007bell"))
    }
}
