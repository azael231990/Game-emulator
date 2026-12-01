package com.example.pe

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Generates a genuine, standards-compliant 32-bit x86 Windows PE32 executable
 * ("arachne_dungeon.exe") containing real i386 machine code and real KERNEL32/USER32/GDI32
 * IAT imports. It runs directly inside the ArachneWin x86-32 VM to demonstrate and test
 * Spiderweb-style tile rendering, torch flicker, keyboard/NumPad movement, and mouse click-to-move.
 */
object SamplePeBuilder {

    const val SAMPLE_ASSET_ID = "builtin://arachne_dungeon.exe"

    // Virtual memory layout
    private const val IMAGE_BASE = 0x00400000
    private const val TEXT_RVA = 0x1000
    private const val RDATA_RVA = 0x2000
    private const val DATA_RVA = 0x3000
    private const val IDATA_RVA = 0x4000

    private const val TEXT_VA = IMAGE_BASE + TEXT_RVA
    private const val RDATA_VA = IMAGE_BASE + RDATA_RVA
    private const val DATA_VA = IMAGE_BASE + DATA_RVA
    private const val IDATA_VA = IMAGE_BASE + IDATA_RVA

    // .data variable offsets
    private const val VAR_PLAYER_X = DATA_VA + 0x00
    private const val VAR_PLAYER_Y = DATA_VA + 0x04
    private const val VAR_HP = DATA_VA + 0x08
    private const val VAR_SP = DATA_VA + 0x0C
    private const val VAR_GOLD = DATA_VA + 0x10
    private const val VAR_TURNS = DATA_VA + 0x14
    private const val VAR_TORCH = DATA_VA + 0x18
    private const val VAR_CHEST = DATA_VA + 0x1C
    private const val VAR_SLIME_ALIVE = DATA_VA + 0x20
    private const val VAR_SLIME_HP = DATA_VA + 0x24
    private const val VAR_LAST_MSG = DATA_VA + 0x28
    private const val VAR_HINST = DATA_VA + 0x2C
    private const val VAR_HWND = DATA_VA + 0x30
    private const val VAR_WNDCLASS = DATA_VA + 0x40   // 40 bytes
    private const val VAR_MSG = DATA_VA + 0x70        // 28 bytes
    private const val VAR_PAINTSTRUCT = DATA_VA + 0x90 // 64 bytes
    private const val VAR_RECT = DATA_VA + 0xD0       // 16 bytes
    private const val VAR_STAT_BUF = DATA_VA + 0x100  // 128 bytes
    private const val VAR_LOOP_X = DATA_VA + 0x180
    private const val VAR_LOOP_Y = DATA_VA + 0x184
    private const val VAR_TMP_BRUSH = DATA_VA + 0x188

    // Registers
    private const val EAX = 0
    private const val ECX = 1
    private const val EDX = 2
    private const val EBX = 3
    private const val ESP = 4
    private const val EBP = 5
    private const val ESI = 6
    private const val EDI = 7

    fun buildSamplePe(): ByteArray {
        // 1. Build .rdata string pool
        val rdata = ByteArrayOutputStream()
        val strMap = mutableMapOf<String, Int>()
        fun addStr(key: String, text: String): Int {
            val va = RDATA_VA + rdata.size()
            rdata.write(text.toByteArray(Charsets.US_ASCII))
            rdata.write(0)
            strMap[key] = va
            return va
        }

        val sClass = addStr("cls", "ArachneCrpgWindow")
        val sTitle = addStr("title", "ArachneWin CRPG Harness (Win32 x86)")
        val sHeader = addStr("hdr", "ARACHNE BASALT CAVERN  |  x86-32 GDI32 + USER32 VM")
        val sRoster = addStr("roster", "PARTY ROSTER")
        val sHero = addStr("hero", "Corin  (Lv 4 Mage-Knight)")
        val sFmtHp = addStr("fmtHp", "HP: %d / 48    SP: %d / 24")
        val sFmtStats = addStr("fmtStats", "Gold: %d      Turns: %d")
        val sFmtSlime = addStr("fmtSlime", "Cave Slime HP: %d / 18")
        val sSlimeDead = addStr("slimeDead", "Cave Slime: Vanquished")
        val sControls1 = addStr("ctrl1", "NumPad / WASD / Tap: Move")
        val sControls2 = addStr("ctrl2", "F: Strike  C: Flame Bolt")
        val sControls3 = addStr("ctrl3", "G: Open Chest   R: Rest")
        val sMsg0 = addStr("m0", "Entered the Basalt Caverns. Tap a tile or press NumPad/WASD.")
        val sMsg1 = addStr("m1", "Party advances cautiously across cold cavern flagstones.")
        val sMsg2 = addStr("m2", "Solid basalt blocks your path.")
        val sMsg3 = addStr("m3", "Opened ironbound chest! Recovered 50 Gold & healing salve.")
        val sMsg4 = addStr("m4", "Corin strikes the Cave Slime with steel for 7 damage!")
        val sMsg5 = addStr("m5", "Cave Slime dissolves into glowing ichor! (+35 Gold)")
        val sMsg6 = addStr("m6", "Arcane Flame Bolt sears the Cave Slime for 9 damage! (-6 SP)")
        val sMsg7 = addStr("m7", "Rested by the brazier. Recovered HP and arcane SP.")
        val sMsg8 = addStr("m8", "Not enough SP to cast Flame Bolt (needs 6 SP)!")
        val sMsg9 = addStr("m9", "No enemy in melee range! Move closer or press C to cast.")
        val sHeroTag = addStr("pc", "@")
        val sSlimeTag = addStr("sl", "S")
        val sChestTag = addStr("ch", "$")

        // 2. Build .idata (Imports for KERNEL32.dll, USER32.dll, GDI32.dll)
        val importsSpec = linkedMapOf(
            "KERNEL32.dll" to listOf("GetModuleHandleA", "ExitProcess"),
            "USER32.dll" to listOf(
                "RegisterClassA", "CreateWindowExA", "ShowWindow", "UpdateWindow",
                "GetMessageA", "TranslateMessage", "DispatchMessageA", "DefWindowProcA",
                "PostQuitMessage", "BeginPaint", "EndPaint", "FillRect",
                "InvalidateRect", "SetTimer", "LoadCursorA", "wsprintfA"
            ),
            "GDI32.dll" to listOf(
                "CreateSolidBrush", "SelectObject", "DeleteObject",
                "SetTextColor", "SetBkColor", "SetBkMode", "TextOutA", "Rectangle"
            )
        )

        val idataLayout = buildIdataSection(importsSpec)
        val iat = idataLayout.iatVaMap

        // 3. Assemble .text x86-32 machine code
        val asm = MiniX86Asm(TEXT_VA)

        // Entry point: WinMainCRTStartup
        asm.label("entry")
        // GetModuleHandleA(0)
        asm.pushImm(0)
        asm.callMem(iat.getValue("GetModuleHandleA"))
        asm.movMemFromReg(VAR_HINST, EAX)

        // Initialize game state in .data
        asm.movMemImm(VAR_PLAYER_X, 2)
        asm.movMemImm(VAR_PLAYER_Y, 4)
        asm.movMemImm(VAR_HP, 48)
        asm.movMemImm(VAR_SP, 24)
        asm.movMemImm(VAR_GOLD, 120)
        asm.movMemImm(VAR_TURNS, 0)
        asm.movMemImm(VAR_TORCH, 0)
        asm.movMemImm(VAR_CHEST, 0)
        asm.movMemImm(VAR_SLIME_ALIVE, 1)
        asm.movMemImm(VAR_SLIME_HP, 18)
        asm.movMemImm(VAR_LAST_MSG, 0)

        // Setup WNDCLASSA (40 bytes at VAR_WNDCLASS)
        // style = 3 (CS_HREDRAW | CS_VREDRAW)
        asm.movMemImm(VAR_WNDCLASS + 0, 3)
        // lpfnWndProc = wndProc
        asm.movMemLabelAddr(VAR_WNDCLASS + 4, "wndProc")
        // cbClsExtra = 0, cbWndExtra = 0
        asm.movMemImm(VAR_WNDCLASS + 8, 0)
        asm.movMemImm(VAR_WNDCLASS + 12, 0)
        // hInstance
        asm.movRegFromMem(EAX, VAR_HINST)
        asm.movMemFromReg(VAR_WNDCLASS + 16, EAX)
        // hIcon = 0
        asm.movMemImm(VAR_WNDCLASS + 20, 0)
        // hCursor = LoadCursorA(0, IDC_ARROW=32512)
        asm.pushImm(32512)
        asm.pushImm(0)
        asm.callMem(iat.getValue("LoadCursorA"))
        asm.movMemFromReg(VAR_WNDCLASS + 24, EAX)
        // hbrBackground = 0 (we paint everything in WM_PAINT)
        asm.movMemImm(VAR_WNDCLASS + 28, 0)
        // lpszMenuName = 0
        asm.movMemImm(VAR_WNDCLASS + 32, 0)
        // lpszClassName = sClass
        asm.movMemImm(VAR_WNDCLASS + 36, sClass)

        // RegisterClassA(&wc)
        asm.pushImm(VAR_WNDCLASS)
        asm.callMem(iat.getValue("RegisterClassA"))

        // CreateWindowExA(0, sClass, sTitle, WS_OVERLAPPEDWINDOW(0x00CF0000), 0, 0, 800, 600, 0, 0, hInst, 0)
        asm.pushImm(0)
        asm.movRegFromMem(EAX, VAR_HINST)
        asm.pushReg(EAX)
        asm.pushImm(0)
        asm.pushImm(0)
        asm.pushImm(600)
        asm.pushImm(800)
        asm.pushImm(0)
        asm.pushImm(0)
        asm.pushImm(0x00CF0000)
        asm.pushImm(sTitle)
        asm.pushImm(sClass)
        asm.pushImm(0)
        asm.callMem(iat.getValue("CreateWindowExA"))
        asm.movMemFromReg(VAR_HWND, EAX)

        // ShowWindow(hwnd, 5), UpdateWindow(hwnd)
        asm.pushImm(5)
        asm.pushReg(EAX)
        asm.callMem(iat.getValue("ShowWindow"))

        asm.movRegFromMem(EAX, VAR_HWND)
        asm.pushReg(EAX)
        asm.callMem(iat.getValue("UpdateWindow"))

        // SetTimer(hwnd, 1, 140, 0)
        asm.pushImm(0)
        asm.pushImm(140)
        asm.pushImm(1)
        asm.movRegFromMem(EAX, VAR_HWND)
        asm.pushReg(EAX)
        asm.callMem(iat.getValue("SetTimer"))

        // Message loop
        asm.label("msgLoop")
        asm.pushImm(0)
        asm.pushImm(0)
        asm.pushImm(0)
        asm.pushImm(VAR_MSG)
        asm.callMem(iat.getValue("GetMessageA"))
        asm.testRegReg(EAX, EAX)
        asm.jcc(0x84, "msgDone") // jz msgDone
        asm.pushImm(VAR_MSG)
        asm.callMem(iat.getValue("TranslateMessage"))
        asm.pushImm(VAR_MSG)
        asm.callMem(iat.getValue("DispatchMessageA"))
        asm.jmp("msgLoop")

        asm.label("msgDone")
        asm.pushImm(0)
        asm.callMem(iat.getValue("ExitProcess"))

        // Helper: tryMove(dx in EBX, dy in EDX)
        asm.label("tryMove")
        asm.movRegFromMem(EAX, VAR_PLAYER_X)
        asm.addRegReg(EAX, EBX)
        asm.movRegFromMem(ECX, VAR_PLAYER_Y)
        asm.addRegReg(ECX, EDX)
        // Bounds check: 1 <= x <= 10, 1 <= y <= 7
        asm.cmpRegImm(EAX, 1)
        asm.jcc(0x8C, "moveBlocked") // jl
        asm.cmpRegImm(EAX, 10)
        asm.jcc(0x8F, "moveBlocked") // jg
        asm.cmpRegImm(ECX, 1)
        asm.jcc(0x8C, "moveBlocked")
        asm.cmpRegImm(ECX, 7)
        asm.jcc(0x8F, "moveBlocked")
        // Pillar checks: (4,2) and (7,5) and braziers (2,2), (9,6)
        // Check (4,2)
        asm.cmpRegImm(EAX, 4)
        asm.jcc(0x85, "chkP2")
        asm.cmpRegImm(ECX, 2)
        asm.jcc(0x84, "moveBlocked")
        asm.label("chkP2")
        asm.cmpRegImm(EAX, 7)
        asm.jcc(0x85, "chkSlime")
        asm.cmpRegImm(ECX, 5)
        asm.jcc(0x84, "moveBlocked")
        asm.label("chkSlime")
        // Check stepping onto live slime at (7,3) -> attack instead!
        asm.cmpRegImm(EAX, 7)
        asm.jcc(0x85, "chkChest")
        asm.cmpRegImm(ECX, 3)
        asm.jcc(0x85, "chkChest")
        asm.movRegFromMem(EDX, VAR_SLIME_ALIVE)
        asm.testRegReg(EDX, EDX)
        asm.jcc(0x84, "chkChest")
        asm.jmp("doStrike")

        asm.label("chkChest")
        // Check stepping onto unopened chest at (9,2) -> open it!
        asm.cmpRegImm(EAX, 9)
        asm.jcc(0x85, "commitMove")
        asm.cmpRegImm(ECX, 2)
        asm.jcc(0x85, "commitMove")
        asm.movRegFromMem(EDX, VAR_CHEST)
        asm.testRegReg(EDX, EDX)
        asm.jcc(0x85, "commitMove")
        asm.jmp("doOpenChest")

        asm.label("commitMove")
        asm.movMemFromReg(VAR_PLAYER_X, EAX)
        asm.movMemFromReg(VAR_PLAYER_Y, ECX)
        asm.movRegFromMem(EAX, VAR_TURNS)
        asm.incReg(EAX)
        asm.movMemFromReg(VAR_TURNS, EAX)
        asm.movMemImm(VAR_LAST_MSG, 1)
        asm.jmp("invalidateNow")

        asm.label("moveBlocked")
        asm.movMemImm(VAR_LAST_MSG, 2)
        asm.jmp("invalidateNow")

        asm.label("doOpenChest")
        asm.movMemImm(VAR_CHEST, 1)
        asm.movRegFromMem(EAX, VAR_GOLD)
        asm.addRegImm(EAX, 50)
        asm.movMemFromReg(VAR_GOLD, EAX)
        asm.movMemImm(VAR_HP, 48)
        asm.movRegFromMem(EAX, VAR_TURNS)
        asm.incReg(EAX)
        asm.movMemFromReg(VAR_TURNS, EAX)
        asm.movMemImm(VAR_LAST_MSG, 3)
        asm.jmp("invalidateNow")

        asm.label("doStrike")
        asm.movRegFromMem(EAX, VAR_SLIME_ALIVE)
        asm.testRegReg(EAX, EAX)
        asm.jcc(0x84, "noTarget")
        // Check Manhattan distance <= 2 from (7,3)
        asm.movRegFromMem(EAX, VAR_PLAYER_X)
        asm.subRegImm(EAX, 7)
        asm.cmpRegImm(EAX, -1)
        asm.jcc(0x8C, "noTarget")
        asm.cmpRegImm(EAX, 1)
        asm.jcc(0x8F, "noTarget")
        asm.movRegFromMem(EAX, VAR_PLAYER_Y)
        asm.subRegImm(EAX, 3)
        asm.cmpRegImm(EAX, -1)
        asm.jcc(0x8C, "noTarget")
        asm.cmpRegImm(EAX, 1)
        asm.jcc(0x8F, "noTarget")
        // Deal 7 dmg
        asm.movRegFromMem(EAX, VAR_SLIME_HP)
        asm.subRegImm(EAX, 7)
        asm.cmpRegImm(EAX, 0)
        asm.jcc(0x8E, "slimeKilled") // jle
        asm.movMemFromReg(VAR_SLIME_HP, EAX)
        asm.movMemImm(VAR_LAST_MSG, 4)
        asm.movRegFromMem(EAX, VAR_TURNS)
        asm.incReg(EAX)
        asm.movMemFromReg(VAR_TURNS, EAX)
        asm.jmp("invalidateNow")

        asm.label("slimeKilled")
        asm.movMemImm(VAR_SLIME_HP, 0)
        asm.movMemImm(VAR_SLIME_ALIVE, 0)
        asm.movRegFromMem(EAX, VAR_GOLD)
        asm.addRegImm(EAX, 35)
        asm.movMemFromReg(VAR_GOLD, EAX)
        asm.movMemImm(VAR_LAST_MSG, 5)
        asm.movRegFromMem(EAX, VAR_TURNS)
        asm.incReg(EAX)
        asm.movMemFromReg(VAR_TURNS, EAX)
        asm.jmp("invalidateNow")

        asm.label("noTarget")
        asm.movMemImm(VAR_LAST_MSG, 9)
        asm.jmp("invalidateNow")

        asm.label("doCast")
        asm.movRegFromMem(EAX, VAR_SP)
        asm.cmpRegImm(EAX, 6)
        asm.jcc(0x8C, "noSp")
        asm.subRegImm(EAX, 6)
        asm.movMemFromReg(VAR_SP, EAX)
        asm.movRegFromMem(EAX, VAR_SLIME_ALIVE)
        asm.testRegReg(EAX, EAX)
        asm.jcc(0x84, "castNoSlime")
        asm.movRegFromMem(EAX, VAR_SLIME_HP)
        asm.subRegImm(EAX, 9)
        asm.cmpRegImm(EAX, 0)
        asm.jcc(0x8E, "slimeKilled")
        asm.movMemFromReg(VAR_SLIME_HP, EAX)
        asm.label("castNoSlime")
        asm.movMemImm(VAR_LAST_MSG, 6)
        asm.movRegFromMem(EAX, VAR_TURNS)
        asm.incReg(EAX)
        asm.movMemFromReg(VAR_TURNS, EAX)
        asm.jmp("invalidateNow")

        asm.label("noSp")
        asm.movMemImm(VAR_LAST_MSG, 8)
        asm.jmp("invalidateNow")

        asm.label("doRest")
        asm.movMemImm(VAR_HP, 48)
        asm.movMemImm(VAR_SP, 24)
        asm.movRegFromMem(EAX, VAR_TURNS)
        asm.incReg(EAX)
        asm.movMemFromReg(VAR_TURNS, EAX)
        asm.movMemImm(VAR_LAST_MSG, 7)
        asm.jmp("invalidateNow")

        asm.label("invalidateNow")
        asm.pushImm(0)
        asm.pushImm(0)
        asm.movRegFromMem(EAX, VAR_HWND)
        asm.pushReg(EAX)
        asm.callMem(iat.getValue("InvalidateRect"))
        asm.xorRegReg(EAX, EAX)
        asm.jmp("wndRet")

        // WndProc(hwnd [ebp+8], msg [ebp+12], wParam [ebp+16], lParam [ebp+20])
        asm.label("wndProc")
        asm.pushReg(EBP)
        asm.movRegReg(EBP, ESP)
        asm.pushReg(EBX)
        asm.pushReg(ESI)
        asm.pushReg(EDI)

        asm.movRegFromEbp(EAX, 12) // msg
        asm.cmpRegImm(EAX, 0x000F) // WM_PAINT
        asm.jcc(0x84, "onPaint")
        asm.cmpRegImm(EAX, 0x0113) // WM_TIMER
        asm.jcc(0x84, "onTimer")
        asm.cmpRegImm(EAX, 0x0100) // WM_KEYDOWN
        asm.jcc(0x84, "onKeyDown")
        asm.cmpRegImm(EAX, 0x0201) // WM_LBUTTONDOWN
        asm.jcc(0x84, "onLButtonDown")
        asm.cmpRegImm(EAX, 0x0002) // WM_DESTROY
        asm.jcc(0x84, "onDestroy")

        // DefWindowProcA(hwnd, msg, wParam, lParam)
        asm.movRegFromEbp(EAX, 20)
        asm.pushReg(EAX)
        asm.movRegFromEbp(EAX, 16)
        asm.pushReg(EAX)
        asm.movRegFromEbp(EAX, 12)
        asm.pushReg(EAX)
        asm.movRegFromEbp(EAX, 8)
        asm.pushReg(EAX)
        asm.callMem(iat.getValue("DefWindowProcA"))
        asm.jmp("wndRet")

        asm.label("onDestroy")
        asm.pushImm(0)
        asm.callMem(iat.getValue("PostQuitMessage"))
        asm.xorRegReg(EAX, EAX)
        asm.jmp("wndRet")

        asm.label("onTimer")
        asm.movRegFromMem(EAX, VAR_TORCH)
        asm.incReg(EAX)
        asm.andRegImm(EAX, 3)
        asm.movMemFromReg(VAR_TORCH, EAX)
        asm.jmp("invalidateNow")

        asm.label("onKeyDown")
        asm.movRegFromEbp(EAX, 16) // wParam = VK
        // Up: VK_UP(0x26), 'W'(0x57), VK_NUMPAD8(0x68)
        asm.cmpRegImm(EAX, 0x26); asm.jcc(0x84, "mvN")
        asm.cmpRegImm(EAX, 0x57); asm.jcc(0x84, "mvN")
        asm.cmpRegImm(EAX, 0x68); asm.jcc(0x84, "mvN")
        // Down: VK_DOWN(0x28), 'S'(0x53), VK_NUMPAD2(0x62)
        asm.cmpRegImm(EAX, 0x28); asm.jcc(0x84, "mvS")
        asm.cmpRegImm(EAX, 0x53); asm.jcc(0x84, "mvS")
        asm.cmpRegImm(EAX, 0x62); asm.jcc(0x84, "mvS")
        // Left: VK_LEFT(0x25), 'A'(0x41), VK_NUMPAD4(0x64)
        asm.cmpRegImm(EAX, 0x25); asm.jcc(0x84, "mvW")
        asm.cmpRegImm(EAX, 0x41); asm.jcc(0x84, "mvW")
        asm.cmpRegImm(EAX, 0x64); asm.jcc(0x84, "mvW")
        // Right: VK_RIGHT(0x27), 'D'(0x44), VK_NUMPAD6(0x66)
        asm.cmpRegImm(EAX, 0x27); asm.jcc(0x84, "mvE")
        asm.cmpRegImm(EAX, 0x44); asm.jcc(0x84, "mvE")
        asm.cmpRegImm(EAX, 0x66); asm.jcc(0x84, "mvE")
        // Diagonals: NUMPAD7(0x67), 9(0x69), 1(0x61), 3(0x63)
        asm.cmpRegImm(EAX, 0x67); asm.jcc(0x84, "mvNW")
        asm.cmpRegImm(EAX, 0x69); asm.jcc(0x84, "mvNE")
        asm.cmpRegImm(EAX, 0x61); asm.jcc(0x84, "mvSW")
        asm.cmpRegImm(EAX, 0x63); asm.jcc(0x84, "mvSE")
        // Actions: F(0x46), C(0x43), G(0x47), R(0x52), SPACE(0x20), NUMPAD5(0x65)
        asm.cmpRegImm(EAX, 0x46); asm.jcc(0x84, "doStrike")
        asm.cmpRegImm(EAX, 0x43); asm.jcc(0x84, "doCast")
        asm.cmpRegImm(EAX, 0x47); asm.jcc(0x84, "tryChestKey")
        asm.cmpRegImm(EAX, 0x52); asm.jcc(0x84, "doRest")
        asm.cmpRegImm(EAX, 0x20); asm.jcc(0x84, "doRest")
        asm.cmpRegImm(EAX, 0x65); asm.jcc(0x84, "doRest")
        asm.xorRegReg(EAX, EAX)
        asm.jmp("wndRet")

        asm.label("mvN"); asm.movRegImm(EBX, 0); asm.movRegImm(EDX, -1); asm.jmp("tryMove")
        asm.label("mvS"); asm.movRegImm(EBX, 0); asm.movRegImm(EDX, 1); asm.jmp("tryMove")
        asm.label("mvW"); asm.movRegImm(EBX, -1); asm.movRegImm(EDX, 0); asm.jmp("tryMove")
        asm.label("mvE"); asm.movRegImm(EBX, 1); asm.movRegImm(EDX, 0); asm.jmp("tryMove")
        asm.label("mvNW"); asm.movRegImm(EBX, -1); asm.movRegImm(EDX, -1); asm.jmp("tryMove")
        asm.label("mvNE"); asm.movRegImm(EBX, 1); asm.movRegImm(EDX, -1); asm.jmp("tryMove")
        asm.label("mvSW"); asm.movRegImm(EBX, -1); asm.movRegImm(EDX, 1); asm.jmp("tryMove")
        asm.label("mvSE"); asm.movRegImm(EBX, 1); asm.movRegImm(EDX, 1); asm.jmp("tryMove")

        asm.label("tryChestKey")
        // Open chest if within 1 tile of (9,2)
        asm.movRegFromMem(EAX, VAR_CHEST)
        asm.testRegReg(EAX, EAX)
        asm.jcc(0x85, "moveBlocked")
        asm.movRegFromMem(EAX, VAR_PLAYER_X)
        asm.cmpRegImm(EAX, 8)
        asm.jcc(0x8C, "moveBlocked")
        asm.movRegFromMem(EAX, VAR_PLAYER_Y)
        asm.cmpRegImm(EAX, 3)
        asm.jcc(0x8F, "moveBlocked")
        asm.jmp("doOpenChest")

        // Mouse click-to-move in grid (origin 20,48, tile 44x44)
        asm.label("onLButtonDown")
        asm.movRegFromEbp(EAX, 20)
        asm.andRegImm(EAX, 0xFFFF) // mouseX
        asm.subRegImm(EAX, 20)
        asm.cmpRegImm(EAX, 0)
        asm.jcc(0x8C, "clickDone")
        asm.cmpRegImm(EAX, 528)
        asm.jcc(0x8D, "clickDone") // jge
        // tileX = mouseX / 44
        asm.cdq()
        asm.movRegImm(ECX, 44)
        asm.idivReg(ECX)
        asm.movRegReg(ESI, EAX) // targetX

        asm.movRegFromEbp(EAX, 20)
        asm.shrRegImm(EAX, 16)
        asm.andRegImm(EAX, 0xFFFF) // mouseY
        asm.subRegImm(EAX, 48)
        asm.cmpRegImm(EAX, 0)
        asm.jcc(0x8C, "clickDone")
        asm.cmpRegImm(EAX, 396)
        asm.jcc(0x8D, "clickDone")
        asm.cdq()
        asm.movRegImm(ECX, 44)
        asm.idivReg(ECX)
        asm.movRegReg(EDI, EAX) // targetY

        // dx = sign(targetX - playerX), dy = sign(targetY - playerY)
        asm.xorRegReg(EBX, EBX)
        asm.movRegFromMem(EAX, VAR_PLAYER_X)
        asm.cmpRegReg(ESI, EAX)
        asm.jcc(0x84, "clkDy")
        asm.jcc(0x8F, "clkDxPos")
        asm.movRegImm(EBX, -1)
        asm.jmp("clkDy")
        asm.label("clkDxPos")
        asm.movRegImm(EBX, 1)

        asm.label("clkDy")
        asm.xorRegReg(EDX, EDX)
        asm.movRegFromMem(EAX, VAR_PLAYER_Y)
        asm.cmpRegReg(EDI, EAX)
        asm.jcc(0x84, "clkCheckZero")
        asm.jcc(0x8F, "clkDyPos")
        asm.movRegImm(EDX, -1)
        asm.jmp("clkCheckZero")
        asm.label("clkDyPos")
        asm.movRegImm(EDX, 1)

        asm.label("clkCheckZero")
        asm.movRegReg(EAX, EBX)
        asm.orRegReg(EAX, EDX)
        asm.testRegReg(EAX, EAX)
        asm.jcc(0x84, "doRest") // clicked self = rest!
        asm.jmp("tryMove")

        asm.label("clickDone")
        asm.xorRegReg(EAX, EAX)
        asm.jmp("wndRet")

        // WM_PAINT
        asm.label("onPaint")
        asm.pushImm(VAR_PAINTSTRUCT)
        asm.movRegFromEbp(EAX, 8)
        asm.pushReg(EAX)
        asm.callMem(iat.getValue("BeginPaint"))
        asm.movRegReg(ESI, EAX) // ESI = HDC throughout paint

        // Helper macro-like inline: Fill full background (0,0,800,600) with #111318 (BGR = 0x181311)
        asm.pushImm(0x181311)
        asm.callMem(iat.getValue("CreateSolidBrush"))
        asm.movRegReg(EDI, EAX)
        asm.movMemImm(VAR_RECT + 0, 0)
        asm.movMemImm(VAR_RECT + 4, 0)
        asm.movMemImm(VAR_RECT + 8, 800)
        asm.movMemImm(VAR_RECT + 12, 600)
        asm.pushReg(EDI)
        asm.pushImm(VAR_RECT)
        asm.pushReg(ESI)
        asm.callMem(iat.getValue("FillRect"))
        asm.pushReg(EDI)
        asm.callMem(iat.getValue("DeleteObject"))

        // Draw top header bar
        asm.pushImm(0x003CC8F0) // BGR amber gold
        asm.pushReg(ESI)
        asm.callMem(iat.getValue("SetTextColor"))
        asm.pushImm(0x00181311)
        asm.pushReg(ESI)
        asm.callMem(iat.getValue("SetBkColor"))
        asm.pushImm(49)
        asm.pushImm(sHeader)
        asm.pushImm(16)
        asm.pushImm(22)
        asm.pushReg(ESI)
        asm.callMem(iat.getValue("TextOutA"))

        // Draw 12x9 dungeon grid (loop y=0..8, x=0..11)
        asm.movMemImm(VAR_LOOP_Y, 0)
        asm.label("loopY")
        asm.movMemImm(VAR_LOOP_X, 0)
        asm.label("loopX")
        asm.movRegFromMem(EBX, VAR_LOOP_X) // x
        asm.movRegFromMem(EDX, VAR_LOOP_Y) // y

        // Pick tile color in EAX (BGR)
        // Wall if x==0 || x==11 || y==0 || y==8 || (x==4 && y==2) || (x==7 && y==5)
        asm.cmpRegImm(EBX, 0); asm.jcc(0x84, "tileWall")
        asm.cmpRegImm(EBX, 11); asm.jcc(0x84, "tileWall")
        asm.cmpRegImm(EDX, 0); asm.jcc(0x84, "tileWall")
        asm.cmpRegImm(EDX, 8); asm.jcc(0x84, "tileWall")
        asm.cmpRegImm(EBX, 4); asm.jcc(0x85, "chkW2")
        asm.cmpRegImm(EDX, 2); asm.jcc(0x84, "tileWall")
        asm.label("chkW2")
        asm.cmpRegImm(EBX, 7); asm.jcc(0x85, "chkBrazier")
        asm.cmpRegImm(EDX, 5); asm.jcc(0x84, "tileWall")

        // Torch brazier at (2,2) or (9,6)
        asm.label("chkBrazier")
        asm.cmpRegImm(EBX, 2); asm.jcc(0x85, "chkBraz2")
        asm.cmpRegImm(EDX, 2); asm.jcc(0x84, "tileTorch")
        asm.label("chkBraz2")
        asm.cmpRegImm(EBX, 9); asm.jcc(0x85, "tileFloor")
        asm.cmpRegImm(EDX, 6); asm.jcc(0x84, "tileTorch")
        asm.jmp("tileFloor")

        asm.label("tileWall")
        asm.movRegImm(EAX, 0x004E4239) // Basalt wall
        asm.jmp("drawTileRect")

        asm.label("tileTorch")
        asm.movRegFromMem(ECX, VAR_TORCH)
        asm.andRegImm(ECX, 1)
        asm.testRegReg(ECX, ECX)
        asm.jcc(0x84, "torchDim")
        asm.movRegImm(EAX, 0x004CE0FF) // Bright torch flame BGR
        asm.jmp("drawTileRect")
        asm.label("torchDim")
        asm.movRegImm(EAX, 0x002898E8) // Warm ember BGR
        asm.jmp("drawTileRect")

        asm.label("tileFloor")
        // Subtle checkerboard slate
        asm.movRegReg(EAX, EBX)
        asm.addRegReg(EAX, EDX)
        asm.andRegImm(EAX, 1)
        asm.testRegReg(EAX, EAX)
        asm.jcc(0x84, "floorDark")
        asm.movRegImm(EAX, 0x002B241E)
        asm.jmp("drawTileRect")
        asm.label("floorDark")
        asm.movRegImm(EAX, 0x00231D18)

        asm.label("drawTileRect")
        asm.pushReg(EAX)
        asm.callMem(iat.getValue("CreateSolidBrush"))
        asm.movMemFromReg(VAR_TMP_BRUSH, EAX)

        // left = 20 + x * 44, top = 48 + y * 44
        asm.movRegFromMem(EAX, VAR_LOOP_X)
        asm.imulRegImm(EAX, 44)
        asm.addRegImm(EAX, 20)
        asm.movMemFromReg(VAR_RECT + 0, EAX)
        asm.addRegImm(EAX, 42)
        asm.movMemFromReg(VAR_RECT + 8, EAX)

        asm.movRegFromMem(EAX, VAR_LOOP_Y)
        asm.imulRegImm(EAX, 44)
        asm.addRegImm(EAX, 48)
        asm.movMemFromReg(VAR_RECT + 4, EAX)
        asm.addRegImm(EAX, 42)
        asm.movMemFromReg(VAR_RECT + 12, EAX)

        asm.movRegFromMem(EAX, VAR_TMP_BRUSH)
        asm.pushReg(EAX)
        asm.pushImm(VAR_RECT)
        asm.pushReg(ESI)
        asm.callMem(iat.getValue("FillRect"))
        asm.movRegFromMem(EAX, VAR_TMP_BRUSH)
        asm.pushReg(EAX)
        asm.callMem(iat.getValue("DeleteObject"))

        // Next x
        asm.movRegFromMem(EAX, VAR_LOOP_X)
        asm.incReg(EAX)
        asm.movMemFromReg(VAR_LOOP_X, EAX)
        asm.cmpRegImm(EAX, 12)
        asm.jcc(0x8C, "loopX")

        // Next y
        asm.movRegFromMem(EAX, VAR_LOOP_Y)
        asm.incReg(EAX)
        asm.movMemFromReg(VAR_LOOP_Y, EAX)
        asm.cmpRegImm(EAX, 9)
        asm.jcc(0x8C, "loopY")

        // Draw Chest at (9, 2)
        asm.movRegFromMem(EAX, VAR_CHEST)
        asm.testRegReg(EAX, EAX)
        asm.jcc(0x85, "chestOpenedColor")
        asm.pushImm(0x0028A8E8) // bright gold BGR
        asm.jmp("drawChestBox")
        asm.label("chestOpenedColor")
        asm.pushImm(0x00334455)
        asm.label("drawChestBox")
        asm.callMem(iat.getValue("CreateSolidBrush"))
        asm.movRegReg(EDI, EAX)
        asm.movMemImm(VAR_RECT + 0, 20 + 9 * 44 + 8)
        asm.movMemImm(VAR_RECT + 4, 48 + 2 * 44 + 8)
        asm.movMemImm(VAR_RECT + 8, 20 + 9 * 44 + 34)
        asm.movMemImm(VAR_RECT + 12, 48 + 2 * 44 + 34)
        asm.pushReg(EDI); asm.pushImm(VAR_RECT); asm.pushReg(ESI); asm.callMem(iat.getValue("FillRect"))
        asm.pushReg(EDI); asm.callMem(iat.getValue("DeleteObject"))
        asm.pushImm(0x00FFFFFF); asm.pushReg(ESI); asm.callMem(iat.getValue("SetTextColor"))
        asm.pushImm(1); asm.pushReg(ESI); asm.callMem(iat.getValue("SetBkMode"))
        asm.pushImm(1); asm.pushImm(sChestTag); asm.pushImm(48 + 2 * 44 + 13); asm.pushImm(20 + 9 * 44 + 16); asm.pushReg(ESI); asm.callMem(iat.getValue("TextOutA"))

        // Draw Cave Slime at (7, 3) if alive
        asm.movRegFromMem(EAX, VAR_SLIME_ALIVE)
        asm.testRegReg(EAX, EAX)
        asm.jcc(0x84, "skipSlime")
        asm.pushImm(0x0094B64D) // verdigris BGR
        asm.callMem(iat.getValue("CreateSolidBrush"))
        asm.movRegReg(EDI, EAX)
        asm.movMemImm(VAR_RECT + 0, 20 + 7 * 44 + 6)
        asm.movMemImm(VAR_RECT + 4, 48 + 3 * 44 + 6)
        asm.movMemImm(VAR_RECT + 8, 20 + 7 * 44 + 36)
        asm.movMemImm(VAR_RECT + 12, 48 + 3 * 44 + 36)
        asm.pushReg(EDI); asm.pushImm(VAR_RECT); asm.pushReg(ESI); asm.callMem(iat.getValue("FillRect"))
        asm.pushReg(EDI); asm.callMem(iat.getValue("DeleteObject"))
        asm.pushImm(0x00102010); asm.pushReg(ESI); asm.callMem(iat.getValue("SetTextColor"))
        asm.pushImm(1); asm.pushImm(sSlimeTag); asm.pushImm(48 + 3 * 44 + 13); asm.pushImm(20 + 7 * 44 + 16); asm.pushReg(ESI); asm.callMem(iat.getValue("TextOutA"))
        asm.label("skipSlime")

        // Draw Player at (playerX, playerY)
        asm.pushImm(0x00D8A844) // royal cerulean/gold highlight
        asm.callMem(iat.getValue("CreateSolidBrush"))
        asm.movRegReg(EDI, EAX)
        asm.movRegFromMem(EAX, VAR_PLAYER_X); asm.imulRegImm(EAX, 44); asm.addRegImm(EAX, 26)
        asm.movMemFromReg(VAR_RECT + 0, EAX); asm.addRegImm(EAX, 30); asm.movMemFromReg(VAR_RECT + 8, EAX)
        asm.movRegFromMem(EAX, VAR_PLAYER_Y); asm.imulRegImm(EAX, 44); asm.addRegImm(EAX, 54)
        asm.movMemFromReg(VAR_RECT + 4, EAX); asm.addRegImm(EAX, 30); asm.movMemFromReg(VAR_RECT + 12, EAX)
        asm.pushReg(EDI); asm.pushImm(VAR_RECT); asm.pushReg(ESI); asm.callMem(iat.getValue("FillRect"))
        asm.pushReg(EDI); asm.callMem(iat.getValue("DeleteObject"))
        asm.pushImm(0x00FFFFFF); asm.pushReg(ESI); asm.callMem(iat.getValue("SetTextColor"))
        asm.movRegFromMem(EBX, VAR_PLAYER_X); asm.imulRegImm(EBX, 44); asm.addRegImm(EBX, 36)
        asm.movRegFromMem(EDX, VAR_PLAYER_Y); asm.imulRegImm(EDX, 44); asm.addRegImm(EDX, 61)
        asm.pushImm(1); asm.pushImm(sHeroTag); asm.pushReg(EDX); asm.pushReg(EBX); asm.pushReg(ESI); asm.callMem(iat.getValue("TextOutA"))

        // Draw Right Roster Panel (562, 48 .. 780, 442)
        asm.pushImm(0x0026201A)
        asm.callMem(iat.getValue("CreateSolidBrush"))
        asm.movRegReg(EDI, EAX)
        asm.movMemImm(VAR_RECT + 0, 562); asm.movMemImm(VAR_RECT + 4, 48)
        asm.movMemImm(VAR_RECT + 8, 780); asm.movMemImm(VAR_RECT + 12, 442)
        asm.pushReg(EDI); asm.pushImm(VAR_RECT); asm.pushReg(ESI); asm.callMem(iat.getValue("FillRect"))
        asm.pushReg(EDI); asm.callMem(iat.getValue("DeleteObject"))

        asm.pushImm(0x003CC8F0); asm.pushReg(ESI); asm.callMem(iat.getValue("SetTextColor"))
        asm.pushImm(12); asm.pushImm(sRoster); asm.pushImm(64); asm.pushImm(578); asm.pushReg(ESI); asm.callMem(iat.getValue("TextOutA"))

        asm.pushImm(0x00E8ECEF); asm.pushReg(ESI); asm.callMem(iat.getValue("SetTextColor"))
        asm.pushImm(25); asm.pushImm(sHero); asm.pushImm(94); asm.pushImm(578); asm.pushReg(ESI); asm.callMem(iat.getValue("TextOutA"))

        // Format HP & SP
        asm.movRegFromMem(EAX, VAR_SP); asm.pushReg(EAX)
        asm.movRegFromMem(EAX, VAR_HP); asm.pushReg(EAX)
        asm.pushImm(sFmtHp); asm.pushImm(VAR_STAT_BUF)
        asm.callMem(iat.getValue("wsprintfA"))
        asm.addRegImm(ESP, 16) // wsprintfA is cdecl!
        asm.pushImm(0x007898F8); asm.pushReg(ESI); asm.callMem(iat.getValue("SetTextColor"))
        asm.pushReg(EAX); asm.pushImm(VAR_STAT_BUF); asm.pushImm(126); asm.pushImm(578); asm.pushReg(ESI); asm.callMem(iat.getValue("TextOutA"))

        // Format Gold & Turns
        asm.movRegFromMem(EAX, VAR_TURNS); asm.pushReg(EAX)
        asm.movRegFromMem(EAX, VAR_GOLD); asm.pushReg(EAX)
        asm.pushImm(sFmtStats); asm.pushImm(VAR_STAT_BUF)
        asm.callMem(iat.getValue("wsprintfA"))
        asm.addRegImm(ESP, 16)
        asm.pushImm(0x0060D0F0); asm.pushReg(ESI); asm.callMem(iat.getValue("SetTextColor"))
        asm.pushReg(EAX); asm.pushImm(VAR_STAT_BUF); asm.pushImm(156); asm.pushImm(578); asm.pushReg(ESI); asm.callMem(iat.getValue("TextOutA"))

        // Format Slime status
        asm.movRegFromMem(EAX, VAR_SLIME_ALIVE)
        asm.testRegReg(EAX, EAX)
        asm.jcc(0x84, "paintSlimeDead")
        asm.movRegFromMem(EAX, VAR_SLIME_HP); asm.pushReg(EAX)
        asm.pushImm(sFmtSlime); asm.pushImm(VAR_STAT_BUF)
        asm.callMem(iat.getValue("wsprintfA"))
        asm.addRegImm(ESP, 12)
        asm.pushImm(0x00ACB64D); asm.pushReg(ESI); asm.callMem(iat.getValue("SetTextColor"))
        asm.pushReg(EAX); asm.pushImm(VAR_STAT_BUF); asm.pushImm(196); asm.pushImm(578); asm.pushReg(ESI); asm.callMem(iat.getValue("TextOutA"))
        asm.jmp("paintControls")

        asm.label("paintSlimeDead")
        asm.pushImm(0x009098A0); asm.pushReg(ESI); asm.callMem(iat.getValue("SetTextColor"))
        asm.pushImm(22); asm.pushImm(sSlimeDead); asm.pushImm(196); asm.pushImm(578); asm.pushReg(ESI); asm.callMem(iat.getValue("TextOutA"))

        asm.label("paintControls")
        asm.pushImm(0x00B8C0CC); asm.pushReg(ESI); asm.callMem(iat.getValue("SetTextColor"))
        asm.pushImm(25); asm.pushImm(sControls1); asm.pushImm(270); asm.pushImm(578); asm.pushReg(ESI); asm.callMem(iat.getValue("TextOutA"))
        asm.pushImm(24); asm.pushImm(sControls2); asm.pushImm(298); asm.pushImm(578); asm.pushReg(ESI); asm.callMem(iat.getValue("TextOutA"))
        asm.pushImm(23); asm.pushImm(sControls3); asm.pushImm(326); asm.pushImm(578); asm.pushReg(ESI); asm.callMem(iat.getValue("TextOutA"))

        // Bottom Log Box (20, 456 .. 780, 570)
        asm.pushImm(0x00241F1A)
        asm.callMem(iat.getValue("CreateSolidBrush"))
        asm.movRegReg(EDI, EAX)
        asm.movMemImm(VAR_RECT + 0, 20); asm.movMemImm(VAR_RECT + 4, 456)
        asm.movMemImm(VAR_RECT + 8, 780); asm.movMemImm(VAR_RECT + 12, 570)
        asm.pushReg(EDI); asm.pushImm(VAR_RECT); asm.pushReg(ESI); asm.callMem(iat.getValue("FillRect"))
        asm.pushReg(EDI); asm.callMem(iat.getValue("DeleteObject"))

        asm.pushImm(0x00E8F0F4); asm.pushReg(ESI); asm.callMem(iat.getValue("SetTextColor"))
        // Select message pointer based on VAR_LAST_MSG
        asm.movRegFromMem(EAX, VAR_LAST_MSG)
        val msgStrs = listOf(sMsg0, sMsg1, sMsg2, sMsg3, sMsg4, sMsg5, sMsg6, sMsg7, sMsg8, sMsg9)
        msgStrs.forEachIndexed { idx, sAddr ->
            if (idx == 0) {
                asm.movRegImm(ECX, sAddr)
            } else {
                asm.cmpRegImm(EAX, idx)
                asm.jcc(0x85, "msgNext$idx")
                asm.movRegImm(ECX, sAddr)
                asm.label("msgNext$idx")
            }
        }
        asm.pushImm(60); asm.pushReg(ECX); asm.pushImm(496); asm.pushImm(42); asm.pushReg(ESI); asm.callMem(iat.getValue("TextOutA"))

        asm.pushImm(VAR_PAINTSTRUCT)
        asm.movRegFromEbp(EAX, 8)
        asm.pushReg(EAX)
        asm.callMem(iat.getValue("EndPaint"))
        asm.xorRegReg(EAX, EAX)

        asm.label("wndRet")
        asm.popReg(EDI)
        asm.popReg(ESI)
        asm.popReg(EBX)
        asm.popReg(EBP)
        asm.ret(16) // stdcall 4 args = 16 bytes

        val textBytes = asm.finalize()

        // Package into valid PE32 file
        return assemblePe32File(
            textBytes = textBytes,
            rdataBytes = rdata.toByteArray(),
            idataBytes = idataLayout.bytes,
            idataDirRva = IDATA_RVA,
            idataDirSize = idataLayout.importDirSize
        )
    }

    private data class IdataLayout(
        val bytes: ByteArray,
        val iatVaMap: Map<String, Int>,
        val importDirSize: Int
    )

    private fun buildIdataSection(specs: Map<String, List<String>>): IdataLayout {
        // Layout inside .idata (at IDATA_RVA):
        // [0..] Import Descriptors: (specs.size + 1) * 20 bytes
        val buf = ByteArray(4096)
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)

        val descCount = specs.size + 1
        val dirSize = descCount * 20
        var cursor = (dirSize + 15) and -16 // align 16

        val iatMap = mutableMapOf<String, Int>()
        var descIdx = 0

        for ((dllName, funcs) in specs) {
            val iltOff = cursor
            cursor += (funcs.size + 1) * 4
            val iatOff = cursor
            cursor += (funcs.size + 1) * 4

            val nameOff = cursor
            val dllBytes = dllName.toByteArray(Charsets.US_ASCII)
            System.arraycopy(dllBytes, 0, buf, nameOff, dllBytes.size)
            cursor += dllBytes.size + 2 // + null + align
            cursor = (cursor + 1) and -2

            funcs.forEachIndexed { fIdx, fnName ->
                val hintNameOff = cursor
                bb.putShort(hintNameOff, 0)
                val fnBytes = fnName.toByteArray(Charsets.US_ASCII)
                System.arraycopy(fnBytes, 0, buf, hintNameOff + 2, fnBytes.size)
                cursor += 2 + fnBytes.size + 1
                cursor = (cursor + 1) and -2

                val hintNameRva = IDATA_RVA + hintNameOff
                bb.putInt(iltOff + fIdx * 4, hintNameRva)
                bb.putInt(iatOff + fIdx * 4, hintNameRva)
                iatMap[fnName] = IMAGE_BASE + IDATA_RVA + iatOff + fIdx * 4
            }

            // Write IMAGE_IMPORT_DESCRIPTOR
            val dOff = descIdx * 20
            bb.putInt(dOff + 0, IDATA_RVA + iltOff) // OriginalFirstThunk
            bb.putInt(dOff + 4, 0)
            bb.putInt(dOff + 8, 0)
            bb.putInt(dOff + 12, IDATA_RVA + nameOff) // Name
            bb.putInt(dOff + 16, IDATA_RVA + iatOff)  // FirstThunk
            descIdx++
        }

        return IdataLayout(
            bytes = buf.copyOf(maxOf(512, (cursor + 511) and -512)),
            iatVaMap = iatMap,
            importDirSize = dirSize
        )
    }

    private fun assemblePe32File(
        textBytes: ByteArray,
        rdataBytes: ByteArray,
        idataBytes: ByteArray,
        idataDirRva: Int,
        idataDirSize: Int
    ): ByteArray {
        fun align512(n: Int): Int = ((n + 511) / 512) * 512
        val headerSize = 1024
        val textRaw = align512(maxOf(textBytes.size, 512))
        val rdataRaw = align512(maxOf(rdataBytes.size, 512))
        val dataRaw = 512
        val idataRaw = align512(maxOf(idataBytes.size, 512))

        val totalSize = headerSize + textRaw + rdataRaw + dataRaw + idataRaw
        val out = ByteArray(totalSize)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

        // DOS header
        bb.putShort(0, 0x5A4D)
        bb.putInt(0x3C, 0x80) // e_lfanew = 0x80

        // PE Signature
        val peOff = 0x80
        bb.putInt(peOff, 0x00004550)

        // COFF File Header (20 bytes at 0x84)
        val coff = peOff + 4
        bb.putShort(coff + 0, 0x014C) // x86 i386
        bb.putShort(coff + 2, 4)      // 4 sections
        bb.putInt(coff + 4, 0x674A1200)
        bb.putShort(coff + 16, 224)   // SizeOfOptionalHeader
        bb.putShort(coff + 18, 0x0103) // Executable | 32-bit

        // Optional Header (224 bytes at 0x98)
        val opt = coff + 20
        bb.putShort(opt + 0, 0x010B)  // PE32
        bb.putInt(opt + 16, TEXT_RVA) // AddressOfEntryPoint
        bb.putInt(opt + 20, TEXT_RVA) // BaseOfCode
        bb.putInt(opt + 24, DATA_RVA) // BaseOfData
        bb.putInt(opt + 28, IMAGE_BASE)
        bb.putInt(opt + 32, 0x1000)   // SectionAlignment
        bb.putInt(opt + 36, 0x200)    // FileAlignment
        bb.putShort(opt + 40, 4)      // MajorOSVersion
        bb.putShort(opt + 48, 4)      // MajorSubsystemVersion
        bb.putInt(opt + 56, 0x5000)   // SizeOfImage
        bb.putInt(opt + 60, headerSize)
        bb.putShort(opt + 68, 2)      // Subsystem: Windows GUI
        bb.putInt(opt + 72, 0x100000) // SizeOfStackReserve
        bb.putInt(opt + 76, 0x10000)
        bb.putInt(opt + 80, 0x100000)
        bb.putInt(opt + 84, 0x10000)
        bb.putInt(opt + 92, 16)       // NumberOfRvaAndSizes
        // DataDirectory[1] = Import Table
        bb.putInt(opt + 96 + 8, idataDirRva)
        bb.putInt(opt + 96 + 12, idataDirSize)

        // Section Headers (at opt + 224)
        var secOff = opt + 224
        var filePtr = headerSize
        fun writeSec(name: String, vSize: Int, rva: Int, rawSz: Int, chars: Int) {
            val nb = name.toByteArray(Charsets.US_ASCII)
            System.arraycopy(nb, 0, out, secOff, minOf(8, nb.size))
            bb.putInt(secOff + 8, vSize)
            bb.putInt(secOff + 12, rva)
            bb.putInt(secOff + 16, rawSz)
            bb.putInt(secOff + 20, filePtr)
            bb.putInt(secOff + 36, chars)
            secOff += 40
            filePtr += rawSz
        }

        val textFileOff = headerSize
        writeSec(".text", textBytes.size, TEXT_RVA, textRaw, 0x60000020)
        val rdataFileOff = textFileOff + textRaw
        writeSec(".rdata", rdataBytes.size, RDATA_RVA, rdataRaw, 0x40000040)
        val dataFileOff = rdataFileOff + rdataRaw
        writeSec(".data", 512, DATA_RVA, dataRaw, -0x3FFFFFC0) // 0xC0000040
        val idataFileOff = dataFileOff + dataRaw
        writeSec(".idata", idataBytes.size, IDATA_RVA, idataRaw, -0x3FFFFFC0)

        System.arraycopy(textBytes, 0, out, textFileOff, textBytes.size)
        System.arraycopy(rdataBytes, 0, out, rdataFileOff, rdataBytes.size)
        System.arraycopy(idataBytes, 0, out, idataFileOff, idataBytes.size)
        return out
    }

    private class MiniX86Asm(private val baseVa: Int) {
        private val out = ByteArrayOutputStream()
        private val labels = mutableMapOf<String, Int>()
        private val rel32Fixups = mutableListOf<Pair<Int, String>>()
        private val abs32Fixups = mutableListOf<Pair<Int, String>>()

        private fun pos() = out.size()
        private fun b(v: Int) = out.write(v and 0xFF)
        private fun d(v: Int) {
            b(v); b(v ushr 8); b(v ushr 16); b(v ushr 24)
        }
        private fun w(v: Int) { b(v); b(v ushr 8) }

        fun label(name: String) { labels[name] = pos() }

        fun pushImm(imm: Int) { b(0x68); d(imm) }
        fun pushReg(r: Int) { b(0x50 + r) }
        fun popReg(r: Int) { b(0x58 + r) }

        fun movRegImm(r: Int, imm: Int) { b(0xB8 + r); d(imm) }
        fun movRegReg(dst: Int, src: Int) { b(0x89); b(0xC0 or (src shl 3) or dst) }
        fun movRegFromMem(r: Int, addr: Int) { b(0x8B); b(0x05 or (r shl 3)); d(addr) }
        fun movMemFromReg(addr: Int, r: Int) { b(0x89); b(0x05 or (r shl 3)); d(addr) }
        fun movMemImm(addr: Int, imm: Int) { b(0xC7); b(0x05); d(addr); d(imm) }
        fun movMemLabelAddr(addr: Int, lbl: String) {
            b(0xC7); b(0x05); d(addr)
            abs32Fixups.add(pos() to lbl)
            d(0)
        }
        fun movRegFromEbp(r: Int, disp8: Int) { b(0x8B); b(0x45 or (r shl 3)); b(disp8) }

        fun addRegReg(dst: Int, src: Int) { b(0x01); b(0xC0 or (src shl 3) or dst) }
        fun addRegImm(r: Int, imm: Int) { b(0x81); b(0xC0 + r); d(imm) }
        fun subRegImm(r: Int, imm: Int) { b(0x81); b(0xE8 + r); d(imm) }
        fun orRegReg(dst: Int, src: Int) { b(0x09); b(0xC0 or (src shl 3) or dst) }
        fun xorRegReg(dst: Int, src: Int) { b(0x31); b(0xC0 or (src shl 3) or dst) }
        fun andRegImm(r: Int, imm: Int) { b(0x81); b(0xE0 + r); d(imm) }
        fun incReg(r: Int) { b(0x40 + r) }
        fun shrRegImm(r: Int, cnt: Int) { b(0xC1); b(0xE8 + r); b(cnt) }
        fun imulRegImm(r: Int, imm: Int) { b(0x69); b(0xC0 or (r shl 3) or r); d(imm) }
        fun cdq() { b(0x99) }
        fun idivReg(r: Int) { b(0xF7); b(0xF8 + r) }

        fun cmpRegImm(r: Int, imm: Int) { b(0x81); b(0xF8 + r); d(imm) }
        fun cmpRegReg(r1: Int, r2: Int) { b(0x39); b(0xC0 or (r2 shl 3) or r1) }
        fun testRegReg(r1: Int, r2: Int) { b(0x85); b(0xC0 or (r2 shl 3) or r1) }

        fun callMem(iatAddr: Int) { b(0xFF); b(0x15); d(iatAddr) }
        fun jmp(lbl: String) { b(0xE9); rel32Fixups.add(pos() to lbl); d(0) }
        fun jcc(opcode2: Int, lbl: String) { b(0x0F); b(opcode2); rel32Fixups.add(pos() to lbl); d(0) }
        fun ret(popBytes: Int = 0) {
            if (popBytes == 0) b(0xC3) else { b(0xC2); w(popBytes) }
        }

        fun finalize(): ByteArray {
            val arr = out.toByteArray()
            val bb = ByteBuffer.wrap(arr).order(ByteOrder.LITTLE_ENDIAN)
            for ((off, lbl) in rel32Fixups) {
                val target = labels.getValue(lbl)
                bb.putInt(off, target - (off + 4))
            }
            for ((off, lbl) in abs32Fixups) {
                val target = labels.getValue(lbl)
                bb.putInt(off, baseVa + target)
            }
            return arr
        }
    }
}
