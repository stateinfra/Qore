package dev.enbraining.minecraft.network

import io.netty.buffer.ByteBuf
import java.nio.charset.StandardCharsets

fun readVarInt(buf: ByteBuf): Int {
    var value = 0
    var position = 0

    while (true) {
        val byte = buf.readByte().toInt()
        value = value or ((byte and 0x7F) shl position)

        if (byte and 0x80 == 0) break

        position += 7
        if (position >= 32) throw RuntimeException("VarInt too big")
    }

    return value
}

fun writeVarInt(buf: ByteBuf, value: Int) {
    var v = value
    while (true) {
        if (v and 0x7F.inv() == 0) {
            buf.writeByte(v)
            return
        }
        buf.writeByte((v and 0x7F) or 0x80)
        v = v ushr 7
    }
}

fun readString(buf: ByteBuf, maxLength: Int = 32767): String {
    val length = readVarInt(buf)
    if (length > maxLength * 4) throw RuntimeException("String too long: $length")
    val bytes = ByteArray(length)
    buf.readBytes(bytes)
    val str = String(bytes, StandardCharsets.UTF_8)
    if (str.length > maxLength) throw RuntimeException("String too long: ${str.length}")
    return str
}

fun writeString(buf: ByteBuf, str: String) {
    val bytes = str.toByteArray(StandardCharsets.UTF_8)
    writeVarInt(buf, bytes.size)
    buf.writeBytes(bytes)
}

fun varIntSize(value: Int): Int {
    var v = value
    var size = 0
    do {
        size++
        v = v ushr 7
    } while (v != 0)
    return size
}
