package net.markdrew.biblebowl.web.ui

import org.w3c.dom.HTMLElement

@JsModule("qrcode-generator")
@JsNonModule
private external fun qrcode(typeNumber: Int, errorCorrection: String): QrCode

private external interface QrCode {
    fun addData(data: String)
    fun make()
    fun getModuleCount(): Int
    fun isDark(row: Int, col: Int): Boolean
}

/** Fills this element with [text] as a QR code. It is made here, so the address goes to nobody else. */
fun HTMLElement.showQrCode(text: String) {
    val code = qrcode(0, "M") // as small as the text allows
    code.addData(text)
    code.make()
    val size = code.getModuleCount()
    val edge = 4 // the white border that scanners need
    val path = buildString {
        for (row in 0 until size) for (col in 0 until size) if (code.isDark(row, col)) append("M${col + edge} ${row + edge}h1v1h-1z")
    }
    val all = size + 2 * edge
    innerHTML = """<svg viewBox="0 0 $all $all" role="img" aria-label="Code to scan to join" shape-rendering="crispEdges">""" +
        """<path fill="#fff" d="M0 0h${all}v${all}H0z"/><path d="$path"/></svg>"""
}
