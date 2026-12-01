package com.example.emu

class CpuFaultException(
    val faultAddress: Int,
    val opcodeBytes: String,
    message: String
) : RuntimeException(message)

data class CpuRegistersSnapshot(
    val eax: Int,
    val ecx: Int,
    val edx: Int,
    val ebx: Int,
    val esp: Int,
    val ebp: Int,
    val esi: Int,
    val edi: Int,
    val eip: Int,
    val eflags: Int,
    val instructionsExecuted: Long
)

class X86Cpu(
    private val mem: Win32Memory,
    private val thunkDispatcher: (thunkId: Int) -> Boolean
) {
    val regs = IntArray(8)
    var eip: Int = 0
    var eflags: Int = 0x00000202
    var instructionCount: Long = 0L
    var halted: Boolean = false
    var waitingForMessage: Boolean = false

    companion object {
        const val EAX = 0
        const val ECX = 1
        const val EDX = 2
        const val EBX = 3
        const val ESP = 4
        const val EBP = 5
        const val ESI = 6
        const val EDI = 7

        const val CF = 0x0001
        const val PF = 0x0004
        const val ZF = 0x0040
        const val SF = 0x0080
        const val DF = 0x0400
        const val OF = 0x0800

        const val THUNK_BASE = 0x7F000000
        const val THUNK_LIMIT = 0x7F040000
        const val CALLBACK_SENTINEL = 0x7FFF0000
    }

    fun reset(entryPoint: Int, stackTop: Int) {
        regs.fill(0)
        regs[ESP] = stackTop
        eip = entryPoint
        eflags = 0x00000202
        instructionCount = 0L
        halted = false
        waitingForMessage = false
    }

    fun snapshot() = CpuRegistersSnapshot(
        eax = regs[EAX],
        ecx = regs[ECX],
        edx = regs[EDX],
        ebx = regs[EBX],
        esp = regs[ESP],
        ebp = regs[EBP],
        esi = regs[ESI],
        edi = regs[EDI],
        eip = eip,
        eflags = eflags,
        instructionsExecuted = instructionCount
    )

    fun push32(value: Int) {
        regs[ESP] -= 4
        mem.writeI32(regs[ESP], value)
    }

    fun pop32(): Int {
        val v = mem.readI32(regs[ESP])
        regs[ESP] += 4
        return v
    }

    private fun push16(value: Int) {
        regs[ESP] -= 2
        mem.writeU16(regs[ESP], value)
    }

    private fun pop16(): Int {
        val v = mem.readU16(regs[ESP])
        regs[ESP] += 2
        return v
    }

    private fun fetchU8(): Int {
        val v = mem.readU8(eip)
        eip++
        return v
    }

    private fun fetchS8(): Int = fetchU8().toByte().toInt()

    private fun fetchU16(): Int {
        val v = mem.readU16(eip)
        eip += 2
        return v
    }

    private fun fetchI32(): Int {
        val v = mem.readI32(eip)
        eip += 4
        return v
    }

    fun runBatch(maxSteps: Int): Int {
        var executed = 0
        waitingForMessage = false
        while (executed < maxSteps && !halted && !waitingForMessage) {
            if (eip == CALLBACK_SENTINEL) break
            step()
            executed++
        }
        return executed
    }

    fun runUntilSentinel(maxSteps: Int = 250_000): Int {
        var executed = 0
        while (executed < maxSteps && !halted && eip != CALLBACK_SENTINEL) {
            step()
            executed++
        }
        return regs[EAX]
    }

    fun step() {
        if (eip in THUNK_BASE until THUNK_LIMIT) {
            val thunkId = (eip - THUNK_BASE) ushr 2
            val shouldContinue = thunkDispatcher(thunkId)
            if (!shouldContinue) {
                waitingForMessage = true
            }
            return
        }
        if (eip == CALLBACK_SENTINEL) return

        val instrStart = eip
        instructionCount++

        var opSize16 = false
        var repMode = 0 // 0=none, 1=REP/REPE, 2=REPNE
        var prefixCount = 0
        var op = fetchU8()

        while (prefixCount < 4) {
            when (op) {
                0x66 -> { opSize16 = true; op = fetchU8(); prefixCount++ }
                0xF3 -> { repMode = 1; op = fetchU8(); prefixCount++ }
                0xF2 -> { repMode = 2; op = fetchU8(); prefixCount++ }
                0x26, 0x2E, 0x36, 0x3E, 0x64, 0x65, 0xF0, 0x67 -> { op = fetchU8(); prefixCount++ }
                else -> break
            }
        }

        when (op) {
            0x90 -> {} // NOP
            0xCC -> { halted = true } // INT 3
            0xC3 -> { eip = pop32() } // RET
            0xC2 -> { val imm = fetchU16(); val ret = pop32(); regs[ESP] += imm; eip = ret } // RET imm16
            0x99 -> { regs[EDX] = if (regs[EAX] < 0) -1 else 0 } // CDQ
            0x98 -> { // CWDE / CBW
                if (opSize16) setReg16(EAX, (regs[EAX] and 0xFF).toByte().toInt())
                else regs[EAX] = regs[EAX].toShort().toInt()
            }
            0x9C -> push32(eflags) // PUSHFD
            0x9D -> eflags = pop32() // POPFD
            0x60 -> { // PUSHAD
                val oldEsp = regs[ESP]
                for (i in 0..7) push32(if (i == ESP) oldEsp else regs[i])
            }
            0x61 -> { // POPAD
                for (i in 7 downTo 0) {
                    val v = pop32()
                    if (i != ESP) regs[i] = v
                }
            }
            in 0x50..0x57 -> {
                val r = op - 0x50
                if (opSize16) push16(regs[r]) else push32(regs[r])
            }
            in 0x58..0x5F -> {
                val r = op - 0x58
                if (opSize16) setReg16(r, pop16()) else regs[r] = pop32()
            }
            0x68 -> {
                if (opSize16) push16(fetchU16()) else push32(fetchI32())
            }
            0x6A -> push32(fetchS8())
            in 0x40..0x47 -> {
                val r = op - 0x40
                if (opSize16) setReg16(r, inc16(regs[r] and 0xFFFF)) else regs[r] = inc32(regs[r])
            }
            in 0x48..0x4F -> {
                val r = op - 0x48
                if (opSize16) setReg16(r, dec16(regs[r] and 0xFFFF)) else regs[r] = dec32(regs[r])
            }
            in 0xB0..0xB7 -> setReg8(op - 0xB0, fetchU8())
            in 0xB8..0xBF -> {
                val r = op - 0xB8
                if (opSize16) setReg16(r, fetchU16()) else regs[r] = fetchI32()
            }
            in 0x91..0x97 -> {
                val r = op - 0x90
                val tmp = regs[EAX]
                regs[EAX] = regs[r]
                regs[r] = tmp
            }

            // ALU r/m8, r8 & r8, r/m8 & AL, imm8
            0x00, 0x08, 0x10, 0x18, 0x20, 0x28, 0x30, 0x38 -> execAluRmReg8(op ushr 3)
            0x02, 0x0A, 0x12, 0x1A, 0x22, 0x2A, 0x32, 0x3A -> execAluRegRm8(op ushr 3)
            0x04, 0x0C, 0x14, 0x1C, 0x24, 0x2C, 0x34, 0x3C -> {
                val imm = fetchU8()
                val res = alu8(op ushr 3, regs[EAX] and 0xFF, imm)
                if ((op ushr 3) != 7) setReg8(EAX, res)
            }

            // ALU r/m32, r32 & r32, r/m32 & EAX, imm32
            0x01, 0x09, 0x11, 0x19, 0x21, 0x29, 0x31, 0x39 -> execAluRmReg32(op ushr 3, opSize16)
            0x03, 0x0B, 0x13, 0x1B, 0x23, 0x2B, 0x33, 0x3B -> execAluRegRm32(op ushr 3, opSize16)
            0x05, 0x0D, 0x15, 0x1D, 0x25, 0x2D, 0x35, 0x3D -> {
                val aluOp = op ushr 3
                if (opSize16) {
                    val res = alu16(aluOp, regs[EAX] and 0xFFFF, fetchU16())
                    if (aluOp != 7) setReg16(EAX, res)
                } else {
                    val res = alu32(aluOp, regs[EAX], fetchI32())
                    if (aluOp != 7) regs[EAX] = res
                }
            }

            // Group 1: 80, 81, 83
            0x80 -> {
                val modrm = decodeModRm()
                val imm = fetchU8()
                val lhs = readRm8(modrm)
                val res = alu8(modrm.reg, lhs, imm)
                if (modrm.reg != 7) writeRm8(modrm, res)
            }
            0x81, 0x83 -> {
                val modrm = decodeModRm()
                val imm = if (op == 0x83) fetchS8() else if (opSize16) fetchU16() else fetchI32()
                if (opSize16) {
                    val res = alu16(modrm.reg, readRm16(modrm), imm and 0xFFFF)
                    if (modrm.reg != 7) writeRm16(modrm, res)
                } else {
                    val res = alu32(modrm.reg, readRm32(modrm), imm)
                    if (modrm.reg != 7) writeRm32(modrm, res)
                }
            }

            // TEST
            0x84 -> {
                val m = decodeModRm()
                logicFlags8(readRm8(m) and getReg8(m.reg))
            }
            0x85 -> {
                val m = decodeModRm()
                if (opSize16) logicFlags16(readRm16(m) and (regs[m.reg] and 0xFFFF))
                else logicFlags32(readRm32(m) and regs[m.reg])
            }
            0xA8 -> logicFlags8((regs[EAX] and 0xFF) and fetchU8())
            0xA9 -> {
                if (opSize16) logicFlags16((regs[EAX] and 0xFFFF) and fetchU16())
                else logicFlags32(regs[EAX] and fetchI32())
            }

            // XCHG
            0x86 -> {
                val m = decodeModRm()
                val a = readRm8(m)
                val b = getReg8(m.reg)
                writeRm8(m, b)
                setReg8(m.reg, a)
            }
            0x87 -> {
                val m = decodeModRm()
                val a = readRm32(m)
                val b = regs[m.reg]
                writeRm32(m, b)
                regs[m.reg] = a
            }

            // MOV variants
            0x88 -> { val m = decodeModRm(); writeRm8(m, getReg8(m.reg)) }
            0x89 -> {
                val m = decodeModRm()
                if (opSize16) writeRm16(m, regs[m.reg]) else writeRm32(m, regs[m.reg])
            }
            0x8A -> { val m = decodeModRm(); setReg8(m.reg, readRm8(m)) }
            0x8B -> {
                val m = decodeModRm()
                if (opSize16) setReg16(m.reg, readRm16(m)) else regs[m.reg] = readRm32(m)
            }
            0x8D -> { val m = decodeModRm(); regs[m.reg] = m.ea } // LEA
            0x8F -> { val m = decodeModRm(); writeRm32(m, pop32()) } // POP r/m32
            0xA0 -> setReg8(EAX, mem.readU8(fetchI32()))
            0xA1 -> {
                val addr = fetchI32()
                if (opSize16) setReg16(EAX, mem.readU16(addr)) else regs[EAX] = mem.readI32(addr)
            }
            0xA2 -> mem.writeU8(fetchI32(), getReg8(EAX))
            0xA3 -> {
                val addr = fetchI32()
                if (opSize16) mem.writeU16(addr, regs[EAX]) else mem.writeI32(addr, regs[EAX])
            }
            0xC6 -> { val m = decodeModRm(); writeRm8(m, fetchU8()) }
            0xC7 -> {
                val m = decodeModRm()
                if (opSize16) writeRm16(m, fetchU16()) else writeRm32(m, fetchI32())
            }

            // String ops
            0xA4 -> execStringOp(repMode, isWord = false, opType = 0) // MOVSB
            0xA5 -> execStringOp(repMode, isWord = true, opType = 0, opSize16 = opSize16) // MOVSD/W
            0xA6 -> execStringOp(repMode, isWord = false, opType = 1) // CMPSB
            0xAA -> execStringOp(repMode, isWord = false, opType = 2) // STOSB
            0xAB -> execStringOp(repMode, isWord = true, opType = 2, opSize16 = opSize16) // STOSD/W
            0xAC -> { // LODSB
                val delta = if ((eflags and DF) != 0) -1 else 1
                setReg8(EAX, mem.readU8(regs[ESI]))
                regs[ESI] += delta
            }
            0xAE -> execStringOp(repMode, isWord = false, opType = 3) // SCASB

            // Shifts C0, C1, D0, D1, D2, D3
            0xC0 -> { val m = decodeModRm(); writeRm8(m, shift8(m.reg, readRm8(m), fetchU8() and 31)) }
            0xC1 -> {
                val m = decodeModRm()
                val cnt = fetchU8() and 31
                if (opSize16) writeRm16(m, shift16(m.reg, readRm16(m), cnt))
                else writeRm32(m, shift32(m.reg, readRm32(m), cnt))
            }
            0xD0 -> { val m = decodeModRm(); writeRm8(m, shift8(m.reg, readRm8(m), 1)) }
            0xD1 -> {
                val m = decodeModRm()
                if (opSize16) writeRm16(m, shift16(m.reg, readRm16(m), 1))
                else writeRm32(m, shift32(m.reg, readRm32(m), 1))
            }
            0xD2 -> { val m = decodeModRm(); writeRm8(m, shift8(m.reg, readRm8(m), regs[ECX] and 31)) }
            0xD3 -> {
                val m = decodeModRm()
                val cnt = regs[ECX] and 31
                if (opSize16) writeRm16(m, shift16(m.reg, readRm16(m), cnt))
                else writeRm32(m, shift32(m.reg, readRm32(m), cnt))
            }

            // IMUL 3-op
            0x69 -> {
                val m = decodeModRm()
                val imm = fetchI32()
                val res = readRm32(m).toLong() * imm.toLong()
                regs[m.reg] = res.toInt()
                setMulFlags(res != res.toInt().toLong())
            }
            0x6B -> {
                val m = decodeModRm()
                val imm = fetchS8()
                val res = readRm32(m).toLong() * imm.toLong()
                regs[m.reg] = res.toInt()
                setMulFlags(res != res.toInt().toLong())
            }

            // Jumps & Calls
            0xE8 -> { val rel = fetchI32(); push32(eip); eip += rel }
            0xE9 -> { val rel = fetchI32(); eip += rel }
            0xEB -> { val rel = fetchS8(); eip += rel }
            in 0x70..0x7F -> {
                val rel = fetchS8()
                if (evalCondition(op - 0x70)) eip += rel
            }
            0xE2 -> { // LOOP
                val rel = fetchS8()
                regs[ECX]--
                if (regs[ECX] != 0) eip += rel
            }
            0xE3 -> { // JECXZ
                val rel = fetchS8()
                if (regs[ECX] == 0) eip += rel
            }

            // Group 3: F6, F7
            0xF6 -> execGroup3_8()
            0xF7 -> execGroup3_32(opSize16)

            // Group 4 / 5: FE, FF
            0xFE -> {
                val m = decodeModRm()
                val v = readRm8(m)
                when (m.reg) {
                    0 -> writeRm8(m, inc8(v))
                    1 -> writeRm8(m, dec8(v))
                    else -> throwFault(instrStart, "FE/${m.reg}")
                }
            }
            0xFF -> {
                val m = decodeModRm()
                when (m.reg) {
                    0 -> writeRm32(m, inc32(readRm32(m)))
                    1 -> writeRm32(m, dec32(readRm32(m)))
                    2 -> { val target = readRm32(m); push32(eip); eip = target } // CALL r/m32
                    4 -> { eip = readRm32(m) } // JMP r/m32
                    6 -> { push32(readRm32(m)) } // PUSH r/m32
                    else -> throwFault(instrStart, "FF/${m.reg}")
                }
            }

            // Two-byte 0x0F opcodes
            0x0F -> execTwoByteOpcode(instrStart, opSize16)

            else -> throwFault(instrStart, "%02X".format(op))
        }
    }

    private fun execTwoByteOpcode(instrStart: Int, opSize16: Boolean) {
        val op2 = fetchU8()
        when (op2) {
            in 0x80..0x8F -> {
                val rel = fetchI32()
                if (evalCondition(op2 - 0x80)) eip += rel
            }
            in 0x90..0x9F -> {
                val m = decodeModRm()
                writeRm8(m, if (evalCondition(op2 - 0x90)) 1 else 0)
            }
            in 0x40..0x4F -> { // CMOVcc
                val m = decodeModRm()
                val src = readRm32(m)
                if (evalCondition(op2 - 0x40)) regs[m.reg] = src
            }
            0xAF -> { // IMUL r32, r/m32
                val m = decodeModRm()
                val res = regs[m.reg].toLong() * readRm32(m).toLong()
                regs[m.reg] = res.toInt()
                setMulFlags(res != res.toInt().toLong())
            }
            0xB6 -> { // MOVZX r32, r/m8
                val m = decodeModRm()
                val v = readRm8(m)
                if (opSize16) setReg16(m.reg, v) else regs[m.reg] = v
            }
            0xB7 -> { // MOVZX r32, r/m16
                val m = decodeModRm()
                regs[m.reg] = readRm16(m)
            }
            0xBE -> { // MOVSX r32, r/m8
                val m = decodeModRm()
                val v = readRm8(m).toByte().toInt()
                if (opSize16) setReg16(m.reg, v and 0xFFFF) else regs[m.reg] = v
            }
            0xBF -> { // MOVSX r32, r/m16
                val m = decodeModRm()
                regs[m.reg] = readRm16(m).toShort().toInt()
            }
            0xA3 -> { // BT r/m32, r32
                val m = decodeModRm()
                val bit = regs[m.reg] and 31
                setFlag(CF, ((readRm32(m) ushr bit) and 1) != 0)
            }
            0x31 -> { // RDTSC
                val tsc = instructionCount * 12L
                regs[EAX] = tsc.toInt()
                regs[EDX] = (tsc ushr 32).toInt()
            }
            else -> throwFault(instrStart, "0F %02X".format(op2))
        }
    }

    private fun execGroup3_8() {
        val m = decodeModRm()
        val v = readRm8(m)
        when (m.reg) {
            0, 1 -> logicFlags8(v and fetchU8()) // TEST
            2 -> writeRm8(m, v.inv() and 0xFF) // NOT
            3 -> { // NEG
                val res = (-v) and 0xFF
                setFlag(CF, v != 0)
                setFlag(OF, v == 0x80)
                setSzp8(res)
                writeRm8(m, res)
            }
            4 -> { // MUL
                val res = (regs[EAX] and 0xFF) * v
                setReg16(EAX, res)
                setMulFlags((res ushr 8) != 0)
            }
            5 -> { // IMUL
                val res = (regs[EAX] and 0xFF).toByte().toInt() * v.toByte().toInt()
                setReg16(EAX, res)
                setMulFlags(res != res.toByte().toInt())
            }
            else -> throwFault(eip - 1, "F6/${m.reg}")
        }
    }

    private fun execGroup3_32(opSize16: Boolean) {
        val m = decodeModRm()
        val v = readRm32(m)
        when (m.reg) {
            0, 1 -> {
                if (opSize16) logicFlags16((v and 0xFFFF) and fetchU16())
                else logicFlags32(v and fetchI32())
            }
            2 -> writeRm32(m, v.inv()) // NOT
            3 -> { // NEG
                val res = -v
                setFlag(CF, v != 0)
                setFlag(OF, v == Int.MIN_VALUE)
                setSzp32(res)
                writeRm32(m, res)
            }
            4 -> { // MUL EAX * r/m32
                val res = (regs[EAX].toLong() and 0xFFFFFFFFL) * (v.toLong() and 0xFFFFFFFFL)
                regs[EAX] = res.toInt()
                regs[EDX] = (res ushr 32).toInt()
                setMulFlags(regs[EDX] != 0)
            }
            5 -> { // IMUL EAX * r/m32
                val res = regs[EAX].toLong() * v.toLong()
                regs[EAX] = res.toInt()
                regs[EDX] = (res ushr 32).toInt()
                setMulFlags(res != res.toInt().toLong())
            }
            6 -> { // DIV EDX:EAX / r/m32
                if (v == 0) throwFault(eip, "DIV0")
                val dividend = ((regs[EDX].toLong() and 0xFFFFFFFFL) shl 32) or (regs[EAX].toLong() and 0xFFFFFFFFL)
                val divisor = v.toLong() and 0xFFFFFFFFL
                regs[EAX] = (dividend / divisor).toInt()
                regs[EDX] = (dividend % divisor).toInt()
            }
            7 -> { // IDIV EDX:EAX / r/m32
                if (v == 0) throwFault(eip, "IDIV0")
                val dividend = (regs[EDX].toLong() shl 32) or (regs[EAX].toLong() and 0xFFFFFFFFL)
                val divisor = v.toLong()
                regs[EAX] = (dividend / divisor).toInt()
                regs[EDX] = (dividend % divisor).toInt()
            }
        }
    }

    private fun execStringOp(repMode: Int, isWord: Boolean, opType: Int, opSize16: Boolean = false) {
        val count = if (repMode != 0) regs[ECX] else 1
        if (repMode != 0 && count == 0) return
        val step = (if (isWord) (if (opSize16) 2 else 4) else 1) * (if ((eflags and DF) != 0) -1 else 1)
        var remaining = count
        while (remaining != 0) {
            when (opType) {
                0 -> { // MOVS
                    if (!isWord) mem.writeU8(regs[EDI], mem.readU8(regs[ESI]))
                    else if (opSize16) mem.writeU16(regs[EDI], mem.readU16(regs[ESI]))
                    else mem.writeI32(regs[EDI], mem.readI32(regs[ESI]))
                    regs[ESI] += step
                    regs[EDI] += step
                }
                1 -> { // CMPSB
                    val a = mem.readU8(regs[ESI])
                    val b = mem.readU8(regs[EDI])
                    alu8(7, a, b)
                    regs[ESI] += step
                    regs[EDI] += step
                }
                2 -> { // STOS
                    if (!isWord) mem.writeU8(regs[EDI], regs[EAX] and 0xFF)
                    else if (opSize16) mem.writeU16(regs[EDI], regs[EAX] and 0xFFFF)
                    else mem.writeI32(regs[EDI], regs[EAX])
                    regs[EDI] += step
                }
                3 -> { // SCASB
                    alu8(7, regs[EAX] and 0xFF, mem.readU8(regs[EDI]))
                    regs[EDI] += step
                }
            }
            remaining--
            if (repMode != 0) {
                regs[ECX] = remaining
                if (opType == 1 || opType == 3) {
                    val zf = (eflags and ZF) != 0
                    if (repMode == 1 && !zf) break
                    if (repMode == 2 && zf) break
                }
            }
        }
    }

    private data class ModRm(val isReg: Boolean, val rm: Int, val reg: Int, val ea: Int)

    private fun decodeModRm(): ModRm {
        val b = fetchU8()
        val mod = (b ushr 6) and 3
        val reg = (b ushr 3) and 7
        val rm = b and 7
        if (mod == 3) return ModRm(isReg = true, rm = rm, reg = reg, ea = 0)

        var addr = 0
        if (rm == 4) {
            val sib = fetchU8()
            val scale = 1 shl ((sib ushr 6) and 3)
            val index = (sib ushr 3) and 7
            val base = sib and 7
            val baseVal = if (base == 5 && mod == 0) fetchI32() else regs[base]
            val indexVal = if (index == 4) 0 else regs[index] * scale
            addr = baseVal + indexVal
        } else if (rm == 5 && mod == 0) {
            addr = fetchI32()
        } else {
            addr = regs[rm]
        }

        when (mod) {
            1 -> addr += fetchS8()
            2 -> addr += fetchI32()
        }
        return ModRm(isReg = false, rm = rm, reg = reg, ea = addr)
    }

    private fun getReg8(r: Int): Int =
        if (r < 4) regs[r] and 0xFF else (regs[r - 4] ushr 8) and 0xFF

    private fun setReg8(r: Int, v: Int) {
        val byteVal = v and 0xFF
        if (r < 4) regs[r] = (regs[r] and -0x100) or byteVal
        else {
            val idx = r - 4
            regs[idx] = (regs[idx] and -0xFF01) or (byteVal shl 8)
        }
    }

    private fun setReg16(r: Int, v: Int) {
        regs[r] = (regs[r] and -0x10000) or (v and 0xFFFF)
    }

    private fun readRm8(m: ModRm): Int = if (m.isReg) getReg8(m.rm) else mem.readU8(m.ea)
    private fun writeRm8(m: ModRm, v: Int) {
        if (m.isReg) setReg8(m.rm, v) else mem.writeU8(m.ea, v)
    }

    private fun readRm16(m: ModRm): Int = if (m.isReg) (regs[m.rm] and 0xFFFF) else mem.readU16(m.ea)
    private fun writeRm16(m: ModRm, v: Int) {
        if (m.isReg) setReg16(m.rm, v) else mem.writeU16(m.ea, v)
    }

    private fun readRm32(m: ModRm): Int = if (m.isReg) regs[m.rm] else mem.readI32(m.ea)
    private fun writeRm32(m: ModRm, v: Int) {
        if (m.isReg) regs[m.rm] = v else mem.writeI32(m.ea, v)
    }

    private fun execAluRmReg8(op: Int) {
        val m = decodeModRm()
        val res = alu8(op, readRm8(m), getReg8(m.reg))
        if (op != 7) writeRm8(m, res)
    }

    private fun execAluRegRm8(op: Int) {
        val m = decodeModRm()
        val res = alu8(op, getReg8(m.reg), readRm8(m))
        if (op != 7) setReg8(m.reg, res)
    }

    private fun execAluRmReg32(op: Int, opSize16: Boolean) {
        val m = decodeModRm()
        if (opSize16) {
            val res = alu16(op, readRm16(m), regs[m.reg] and 0xFFFF)
            if (op != 7) writeRm16(m, res)
        } else {
            val res = alu32(op, readRm32(m), regs[m.reg])
            if (op != 7) writeRm32(m, res)
        }
    }

    private fun execAluRegRm32(op: Int, opSize16: Boolean) {
        val m = decodeModRm()
        if (opSize16) {
            val res = alu16(op, regs[m.reg] and 0xFFFF, readRm16(m))
            if (op != 7) setReg16(m.reg, res)
        } else {
            val res = alu32(op, regs[m.reg], readRm32(m))
            if (op != 7) regs[m.reg] = res
        }
    }

    private fun alu8(op: Int, a: Int, b: Int): Int {
        val cfIn = if ((eflags and CF) != 0) 1 else 0
        return when (op) {
            0 -> add8(a, b, 0)
            1 -> logicFlags8(a or b)
            2 -> add8(a, b, cfIn)
            3 -> sub8(a, b, cfIn)
            4 -> logicFlags8(a and b)
            5, 7 -> sub8(a, b, 0)
            6 -> logicFlags8(a xor b)
            else -> a
        }
    }

    private fun alu16(op: Int, a: Int, b: Int): Int {
        val cfIn = if ((eflags and CF) != 0) 1 else 0
        return when (op) {
            0 -> add16(a, b, 0)
            1 -> logicFlags16(a or b)
            2 -> add16(a, b, cfIn)
            3 -> sub16(a, b, cfIn)
            4 -> logicFlags16(a and b)
            5, 7 -> sub16(a, b, 0)
            6 -> logicFlags16(a xor b)
            else -> a
        }
    }

    private fun alu32(op: Int, a: Int, b: Int): Int {
        val cfIn = if ((eflags and CF) != 0) 1 else 0
        return when (op) {
            0 -> add32(a, b, 0)
            1 -> logicFlags32(a or b)
            2 -> add32(a, b, cfIn)
            3 -> sub32(a, b, cfIn)
            4 -> logicFlags32(a and b)
            5, 7 -> sub32(a, b, 0)
            6 -> logicFlags32(a xor b)
            else -> a
        }
    }

    private fun add8(a: Int, b: Int, c: Int): Int {
        val sum = (a and 0xFF) + (b and 0xFF) + c
        val res = sum and 0xFF
        setFlag(CF, sum > 0xFF)
        setFlag(OF, (((a xor res) and (b xor res)) and 0x80) != 0)
        setSzp8(res)
        return res
    }

    private fun sub8(a: Int, b: Int, c: Int): Int {
        val diff = (a and 0xFF) - (b and 0xFF) - c
        val res = diff and 0xFF
        setFlag(CF, diff < 0)
        setFlag(OF, (((a xor b) and (a xor res)) and 0x80) != 0)
        setSzp8(res)
        return res
    }

    private fun add16(a: Int, b: Int, c: Int): Int {
        val sum = (a and 0xFFFF) + (b and 0xFFFF) + c
        val res = sum and 0xFFFF
        setFlag(CF, sum > 0xFFFF)
        setFlag(OF, (((a xor res) and (b xor res)) and 0x8000) != 0)
        setSzp16(res)
        return res
    }

    private fun sub16(a: Int, b: Int, c: Int): Int {
        val diff = (a and 0xFFFF) - (b and 0xFFFF) - c
        val res = diff and 0xFFFF
        setFlag(CF, diff < 0)
        setFlag(OF, (((a xor b) and (a xor res)) and 0x8000) != 0)
        setSzp16(res)
        return res
    }

    private fun add32(a: Int, b: Int, c: Int): Int {
        val ua = a.toLong() and 0xFFFFFFFFL
        val ub = b.toLong() and 0xFFFFFFFFL
        val sum = ua + ub + c
        val res = sum.toInt()
        setFlag(CF, (sum ushr 32) != 0L)
        setFlag(OF, (((a xor res) and (b xor res)) ushr 31) != 0)
        setSzp32(res)
        return res
    }

    private fun sub32(a: Int, b: Int, c: Int): Int {
        val ua = a.toLong() and 0xFFFFFFFFL
        val ub = b.toLong() and 0xFFFFFFFFL
        val diff = ua - ub - c
        val res = diff.toInt()
        setFlag(CF, diff < 0L)
        setFlag(OF, (((a xor b) and (a xor res)) ushr 31) != 0)
        setSzp32(res)
        return res
    }

    private fun inc8(a: Int): Int {
        val res = (a + 1) and 0xFF
        setFlag(OF, a == 0x7F)
        setSzp8(res)
        return res
    }

    private fun dec8(a: Int): Int {
        val res = (a - 1) and 0xFF
        setFlag(OF, a == 0x80)
        setSzp8(res)
        return res
    }

    private fun inc16(a: Int): Int {
        val res = (a + 1) and 0xFFFF
        setFlag(OF, a == 0x7FFF)
        setSzp16(res)
        return res
    }

    private fun dec16(a: Int): Int {
        val res = (a - 1) and 0xFFFF
        setFlag(OF, a == 0x8000)
        setSzp16(res)
        return res
    }

    private fun inc32(a: Int): Int {
        val res = a + 1
        setFlag(OF, a == Int.MAX_VALUE)
        setSzp32(res)
        return res
    }

    private fun dec32(a: Int): Int {
        val res = a - 1
        setFlag(OF, a == Int.MIN_VALUE)
        setSzp32(res)
        return res
    }

    private fun shift8(op: Int, v: Int, cnt: Int): Int {
        if (cnt == 0) return v and 0xFF
        var res = v and 0xFF
        when (op) {
            4, 6 -> {
                setFlag(CF, ((res ushr (8 - cnt)) and 1) != 0)
                res = (res shl cnt) and 0xFF
            }
            5 -> {
                setFlag(CF, ((res ushr (cnt - 1)) and 1) != 0)
                res = res ushr cnt
            }
            7 -> {
                setFlag(CF, ((res ushr (cnt - 1)) and 1) != 0)
                res = (res.toByte().toInt() shr cnt) and 0xFF
            }
            else -> throwFault(eip, "SHF8/$op")
        }
        setSzp8(res)
        return res
    }

    private fun shift16(op: Int, v: Int, cnt: Int): Int {
        if (cnt == 0) return v and 0xFFFF
        var res = v and 0xFFFF
        when (op) {
            4, 6 -> {
                setFlag(CF, ((res ushr (16 - cnt)) and 1) != 0)
                res = (res shl cnt) and 0xFFFF
            }
            5 -> {
                setFlag(CF, ((res ushr (cnt - 1)) and 1) != 0)
                res = res ushr cnt
            }
            7 -> {
                setFlag(CF, ((res ushr (cnt - 1)) and 1) != 0)
                res = (res.toShort().toInt() shr cnt) and 0xFFFF
            }
            else -> throwFault(eip, "SHF16/$op")
        }
        setSzp16(res)
        return res
    }

    private fun shift32(op: Int, v: Int, cnt: Int): Int {
        if (cnt == 0) return v
        var res = v
        when (op) {
            0 -> { // ROL
                val c = cnt and 31
                res = (v shl c) or (v ushr (32 - c))
                setFlag(CF, (res and 1) != 0)
            }
            1 -> { // ROR
                val c = cnt and 31
                res = (v ushr c) or (v shl (32 - c))
                setFlag(CF, (res ushr 31) != 0)
            }
            4, 6 -> { // SHL
                setFlag(CF, ((v ushr (32 - cnt)) and 1) != 0)
                res = v shl cnt
                setSzp32(res)
            }
            5 -> { // SHR
                setFlag(CF, ((v ushr (cnt - 1)) and 1) != 0)
                res = v ushr cnt
                setSzp32(res)
            }
            7 -> { // SAR
                setFlag(CF, ((v ushr (cnt - 1)) and 1) != 0)
                res = v shr cnt
                setSzp32(res)
            }
            else -> throwFault(eip, "SHF32/$op")
        }
        return res
    }

    private fun logicFlags8(res: Int): Int {
        val r = res and 0xFF
        setFlag(CF, false); setFlag(OF, false); setSzp8(r)
        return r
    }

    private fun logicFlags16(res: Int): Int {
        val r = res and 0xFFFF
        setFlag(CF, false); setFlag(OF, false); setSzp16(r)
        return r
    }

    private fun logicFlags32(res: Int): Int {
        setFlag(CF, false); setFlag(OF, false); setSzp32(res)
        return res
    }

    private fun setMulFlags(overflow: Boolean) {
        setFlag(CF, overflow)
        setFlag(OF, overflow)
    }

    private fun setSzp8(res: Int) {
        val r = res and 0xFF
        setFlag(ZF, r == 0)
        setFlag(SF, (r and 0x80) != 0)
        setFlag(PF, (Integer.bitCount(r) and 1) == 0)
    }

    private fun setSzp16(res: Int) {
        val r = res and 0xFFFF
        setFlag(ZF, r == 0)
        setFlag(SF, (r and 0x8000) != 0)
        setFlag(PF, (Integer.bitCount(r and 0xFF) and 1) == 0)
    }

    private fun setSzp32(res: Int) {
        setFlag(ZF, res == 0)
        setFlag(SF, res < 0)
        setFlag(PF, (Integer.bitCount(res and 0xFF) and 1) == 0)
    }

    private fun setFlag(bit: Int, on: Boolean) {
        eflags = if (on) (eflags or bit) else (eflags and bit.inv())
    }

    private fun evalCondition(cc: Int): Boolean {
        val cf = (eflags and CF) != 0
        val pf = (eflags and PF) != 0
        val zf = (eflags and ZF) != 0
        val sf = (eflags and SF) != 0
        val of = (eflags and OF) != 0
        return when (cc and 0xF) {
            0x0 -> of
            0x1 -> !of
            0x2 -> cf
            0x3 -> !cf
            0x4 -> zf
            0x5 -> !zf
            0x6 -> cf || zf
            0x7 -> !cf && !zf
            0x8 -> sf
            0x9 -> !sf
            0xA -> pf
            0xB -> !pf
            0xC -> sf != of
            0xD -> sf == of
            0xE -> zf || (sf != of)
            0xF -> !zf && (sf == of)
            else -> false
        }
    }

    private fun throwFault(addr: Int, opDesc: String): Nothing {
        val bytesStr = (0 until 6).joinToString(" ") { "%02X".format(mem.readU8(addr + it)) }
        throw CpuFaultException(
            faultAddress = addr,
            opcodeBytes = bytesStr,
            message = "Unimplemented x86 instruction '$opDesc' at EIP=0x${addr.toUInt().toString(16).uppercase()} [$bytesStr]"
        )
    }
}
