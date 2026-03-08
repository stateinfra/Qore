package dev.enbraining.minecraft.network

import io.netty.buffer.ByteBuf
import io.netty.channel.ChannelHandlerContext
import io.netty.handler.codec.MessageToByteEncoder

interface OutboundPacket {
    val packetId: Int
    fun write(buf: ByteBuf)
}

class PacketEncoder : MessageToByteEncoder<OutboundPacket>() {

    override fun encode(ctx: ChannelHandlerContext, msg: OutboundPacket, out: ByteBuf) {
        writeVarInt(out, msg.packetId)
        msg.write(out)
    }
}
