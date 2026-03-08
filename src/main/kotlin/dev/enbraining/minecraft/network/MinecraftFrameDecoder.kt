package dev.enbraining.minecraft.network

import io.netty.buffer.ByteBuf
import io.netty.channel.ChannelHandlerContext
import io.netty.handler.codec.ByteToMessageDecoder

class MinecraftFrameDecoder : ByteToMessageDecoder() {

    override fun decode(ctx: ChannelHandlerContext, buf: ByteBuf, out: MutableList<Any>) {
        buf.markReaderIndex()

        val length = try {
            readVarInt(buf)
        } catch (e: Exception) {
            buf.resetReaderIndex()
            return
        }

        if (length < 0) {
            throw RuntimeException("Negative length: $length")
        }

        if (buf.readableBytes() < length) {
            buf.resetReaderIndex()
            return
        }

        out.add(buf.readRetainedSlice(length))
    }
}
