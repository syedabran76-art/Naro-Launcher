package com.narostudios.launcher

import com.narostudios.launcher.core.JvmArgs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JvmArgsTest {
    @Test fun splitsSimple() {
        assertEquals(listOf("-Xmx2G", "-Xms512M"), JvmArgs.parse("-Xmx2G -Xms512M"))
    }

    @Test fun respectsDoubleQuotes() {
        assertEquals(listOf("-Dfoo=bar baz", "-Xmx1G"), JvmArgs.parse("""-Dfoo="bar baz" -Xmx1G"""))
    }

    @Test fun respectsSingleQuotes() {
        assertEquals(listOf("-Dpath=/a b/c"), JvmArgs.parse("-Dpath='/a b/c'"))
    }

    @Test fun escapedQuotesInside() {
        val r = JvmArgs.parseDetailed("""-Dmsg="say \"hi\""""")
        assertNull(r.error)
        assertEquals(1, r.args.size)
        assertTrue(r.args[0].contains("hi"))
    }

    @Test fun unclosedQuoteIsError() {
        val r = JvmArgs.parseDetailed("""-Dfoo="bar""")
        assertNotNull(r.error)
        assertTrue(r.error!!.contains("Unclosed"))
        assertTrue(r.args.isEmpty())
    }

    @Test fun emptyAndBlank() {
        assertTrue(JvmArgs.parse("").isEmpty())
        assertTrue(JvmArgs.parse("   ").isEmpty())
    }

    @Test fun validateOk() {
        assertNull(JvmArgs.validate(listOf("-Xmx2G")))
    }

    @Test fun validateTooMany() {
        val many = (1..70).map { "-D$it=1" }
        assertTrue(JvmArgs.validate(many)!!.contains("Too many"))
    }
}
