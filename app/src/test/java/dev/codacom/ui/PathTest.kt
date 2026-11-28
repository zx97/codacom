package dev.codacom.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PathTest {

    @Test
    fun `resolves absolute and relative entries`() {
        assertEquals("/srv/work/src/demo", resolvePath("/srv/work", "src/demo/"))
        assertEquals("/srv/work/src", resolvePath("/srv/work", "src"))
        assertEquals("/opt/x", resolvePath("/srv/work", "/opt/x"))
    }

    @Test
    fun `collapses dot and dotdot segments`() {
        assertEquals("/home/dev", resolvePath("/srv/work", "../../../home/dev/"))
        assertEquals("/", resolvePath("/a/b", "../.."))
        assertEquals("/a", resolvePath("/a", "./"))
    }

    @Test
    fun `computes parents`() {
        assertEquals("/srv/work", parentPath("/srv/work/project/"))
        assertEquals("/", parentPath("/var"))
        assertEquals("/", parentPath("/"))
        assertEquals("/", parentPath(""))
    }
}
