package dev.enbraining.minecraft.network

import io.netty.buffer.ByteBuf
import io.netty.channel.ChannelHandlerContext
import io.netty.handler.codec.MessageToMessageDecoder

data class RawPacket(val packetId: Int, val payload: ByteBuf)

class PacketDecoder : MessageToMessageDecoder<ByteBuf>() {

    override fun decode(ctx: ChannelHandlerContext, msg: ByteBuf, out: MutableList<Any>) {
        val packetId = readVarInt(msg)
        out.add(RawPacket(packetId, msg.retain()))
    }
}
