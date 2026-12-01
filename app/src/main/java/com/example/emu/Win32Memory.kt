package com.example.emu

class Win32Memory {
    private val pages = HashMap<Int, ByteArray>(256)
    private var nextHeapPtr = 0x02000000
    private var nextVirtualPtr = 0x10000000
    private val heapAllocSizes = HashMap<Int, Int>()

    companion object {
        private const val PAGE_SIZE = 4096
        private const val PAGE_SHIFT = 12
        private const val PAGE_MASK = 0xFFF
    }

    fun reset() {
        pages.clear()
        heapAllocSizes.clear()
        nextHeapPtr = 0x02000000
        nextVirtualPtr = 0x10000000
    }

    private fun getOrCreatePage(pageIndex: Int): ByteArray {
        return pages.getOrPut(pageIndex) { ByteArray(PAGE_SIZE) }
    }

    fun readU8(addr: Int): Int {
        val pageIdx = addr ushr PAGE_SHIFT
        val offset = addr and PAGE_MASK
        val page = pages[pageIdx] ?: return 0
        return page[offset].toInt() and 0xFF
    }

    fun readS8(addr: Int): Int = readU8(addr).toByte().toInt()

    fun readU16(addr: Int): Int {
        val b0 = readU8(addr)
        val b1 = readU8(addr + 1)
        return b0 or (b1 shl 8)
    }

    fun readS16(addr: Int): Int = readU16(addr).toShort().toInt()

    fun readI32(addr: Int): Int {
        val pageIdx = addr ushr PAGE_SHIFT
        val offset = addr and PAGE_MASK
        if (offset <= PAGE_SIZE - 4) {
            val page = pages[pageIdx] ?: return 0
            return (page[offset].toInt() and 0xFF) or
                ((page[offset + 1].toInt() and 0xFF) shl 8) or
                ((page[offset + 2].toInt() and 0xFF) shl 16) or
                ((page[offset + 3].toInt() and 0xFF) shl 24)
        }
        return readU8(addr) or
            (readU8(addr + 1) shl 8) or
            (readU8(addr + 2) shl 16) or
            (readU8(addr + 3) shl 24)
    }

    fun writeU8(addr: Int, value: Int) {
        val pageIdx = addr ushr PAGE_SHIFT
        val offset = addr and PAGE_MASK
        val page = getOrCreatePage(pageIdx)
        page[offset] = (value and 0xFF).toByte()
    }

    fun writeU16(addr: Int, value: Int) {
        writeU8(addr, value)
        writeU8(addr + 1, value ushr 8)
    }

    fun writeI32(addr: Int, value: Int) {
        val pageIdx = addr ushr PAGE_SHIFT
        val offset = addr and PAGE_MASK
        if (offset <= PAGE_SIZE - 4) {
            val page = getOrCreatePage(pageIdx)
            page[offset] = (value and 0xFF).toByte()
            page[offset + 1] = ((value ushr 8) and 0xFF).toByte()
            page[offset + 2] = ((value ushr 16) and 0xFF).toByte()
            page[offset + 3] = ((value ushr 24) and 0xFF).toByte()
            return
        }
        writeU8(addr, value)
        writeU8(addr + 1, value ushr 8)
        writeU8(addr + 2, value ushr 16)
        writeU8(addr + 3, value ushr 24)
    }

    fun writeBytes(addr: Int, bytes: ByteArray, length: Int = bytes.size) {
        for (i in 0 until length) {
            writeU8(addr + i, bytes[i].toInt() and 0xFF)
        }
    }

    fun readBytes(addr: Int, length: Int): ByteArray {
        val out = ByteArray(length)
        for (i in 0 until length) {
            out[i] = readU8(addr + i).toByte()
        }
        return out
    }

    fun readAsciiZ(addr: Int, maxLen: Int = 512): String {
        if (addr == 0) return ""
        val sb = StringBuilder()
        var cur = addr
        while (sb.length < maxLen) {
            val ch = readU8(cur)
            if (ch == 0) break
            sb.append(ch.toChar())
            cur++
        }
        return sb.toString()
    }

    fun readWideZ(addr: Int, maxLen: Int = 512): String {
        if (addr == 0) return ""
        val sb = StringBuilder()
        var cur = addr
        while (sb.length < maxLen) {
            val ch = readU16(cur)
            if (ch == 0) break
            sb.append(ch.toChar())
            cur += 2
        }
        return sb.toString()
    }

    fun writeAsciiZ(addr: Int, text: String) {
        val bytes = text.toByteArray(Charsets.US_ASCII)
        writeBytes(addr, bytes)
        writeU8(addr + bytes.size, 0)
    }

    fun allocHeap(size: Int, zeroInit: Boolean = false): Int {
        val actualSize = maxOf(16, (size + 15) and -16)
        val ptr = nextHeapPtr
        nextHeapPtr += actualSize + 16
        heapAllocSizes[ptr] = actualSize
        if (zeroInit) {
            for (i in 0 until actualSize) writeU8(ptr + i, 0)
        }
        return ptr
    }

    fun reallocHeap(oldPtr: Int, newSize: Int, zeroInit: Boolean = false): Int {
        if (oldPtr == 0) return allocHeap(newSize, zeroInit)
        val oldSize = heapAllocSizes[oldPtr] ?: 0
        val newPtr = allocHeap(newSize, zeroInit)
        val copyLen = minOf(oldSize, newSize)
        for (i in 0 until copyLen) {
            writeU8(newPtr + i, readU8(oldPtr + i))
        }
        return newPtr
    }

    fun getHeapSize(ptr: Int): Int = heapAllocSizes[ptr] ?: 0

    fun virtualAlloc(size: Int): Int {
        val aligned = maxOf(4096, (size + 4095) and -4096)
        val ptr = nextVirtualPtr
        nextVirtualPtr += aligned + 4096
        return ptr
    }
}
