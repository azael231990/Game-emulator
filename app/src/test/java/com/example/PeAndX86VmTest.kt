package com.example

import com.example.emu.Win32Runtime
import com.example.pe.ExecutableFormat
import com.example.pe.PeParser
import com.example.pe.SamplePeBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeAndX86VmTest {

    @Test
    fun samplePe32_parsesAndExecutesWin32GuiLoopAndRendersFramebuffer() {
        val exeBytes = SamplePeBuilder.buildSamplePe()
        val analysis = PeParser.parse("arachne_dungeon.exe", exeBytes)

        assertNull("PE parse error: ${analysis.parseError}", analysis.parseError)
        assertEquals(ExecutableFormat.PE32, analysis.format)
        assertTrue(analysis.canExecuteInBuiltinVm)
        assertEquals(100, analysis.compatibilityPercent)
        assertEquals(3, analysis.imports.size)

        var windowTitle = ""
        val logs = mutableListOf<String>()
        val runtime = Win32Runtime(
            width = 800,
            height = 600,
            onLog = { logs.add(it) },
            onTitleChanged = { windowTitle = it },
            onMessageBox = { _, _ -> }
        )

        runtime.loadPe(exeBytes, analysis, "arachne_dungeon.exe")
        // Run initial setup + CreateWindowExA + UpdateWindow (WM_PAINT) until GetMessageA yields
        runtime.cpu.runBatch(100_000)

        assertEquals("ArachneWin CRPG Harness (Win32 x86)", windowTitle)
        assertTrue("Expected framebuffer to be dirty after initial WM_PAINT", runtime.framebufferDirty)

        // Verify non-background pixels were painted (dungeon tiles, text, roster panel)
        val nonBgPixels = runtime.framebuffer.count { it != 0xFF111318.toInt() }
        assertTrue("Expected rendered GDI32 pixels > 10000, got $nonBgPixels", nonBgPixels > 10_000)

        // Snapshot framebuffer before pressing Right (VK_RIGHT = 0x27)
        val beforeHash = runtime.framebuffer.contentHashCode()
        runtime.postMessage(0x0100, 0x27, 0) // WM_KEYDOWN VK_RIGHT
        runtime.cpu.runBatch(100_000)
        runtime.tickTimersAndWake()
        runtime.cpu.runBatch(100_000)

        val afterMoveHash = runtime.framebuffer.contentHashCode()
        assertTrue("Expected framebuffer to update after player movement", beforeHash != afterMoveHash)
    }
}
