package link.e4mc;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.ByteToMessageCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.List;

class ControlMessageCodec extends ByteToMessageCodec<ControlMessageCodec.ControlMessage> {
    private static final Gson gson = new Gson();
    private static final Logger LOGGER = LoggerFactory.getLogger("e4mc");

    public ControlMessageCodec() {
        super();
    }

    public interface ControlMessage {}

    public static class ProbeCapabilitiesMessageServerbound implements ControlMessage {
        String kind = "probe_capabilities";
        public ProbeCapabilitiesMessageServerbound() {}
    }

    public static class RequestDomainAssignmentMessageServerbound implements ControlMessage {
        String kind = "request_domain_assignment";
        public RequestDomainAssignmentMessageServerbound() {}
    }

    public static class DialtoneRegisterTicketMessageServerbound implements ControlMessage {
        String kind = "dialtone_register_ticket";
        String ticket;
        public DialtoneRegisterTicketMessageServerbound(String ticket) {
            this.ticket = ticket;
        }
    }

    public static class DomainAssignmentCompleteMessageClientbound implements ControlMessage {
        String kind = "domain_assignment_complete";
        String domain;
        public DomainAssignmentCompleteMessageClientbound(String domain) {
            this.domain = domain;
        }
    }

    public static class RequestMessageBroadcastMessageClientbound implements ControlMessage {
        String kind = "request_message_broadcast";
        String message;
        public RequestMessageBroadcastMessageClientbound(String message) {
            this.message = message;
        }
    }

    public static class HasCapabilitiesMessageClientbound implements ControlMessage {
        String kind = "has_capabilities";
        String[] caps;
        public HasCapabilitiesMessageClientbound(String[] caps) {
            this.caps = caps;
        }
    }

    public static class TicketRegisteredMessageClientbound implements ControlMessage {
        String kind = "ticket_registered";
        public TicketRegisteredMessageClientbound() {
        }
    }

    public static class UnknownMessageMessageClientbound implements ControlMessage {
        String kind = "unknown_message";
        public UnknownMessageMessageClientbound() {
        }
    }

    @Override
    protected void encode(ChannelHandlerContext ctx, ControlMessage msg, ByteBuf out) {
        LOGGER.info("writing {}", msg);
        try {
            byte[] json = gson.toJson(msg).getBytes(StandardCharsets.UTF_8);
            writeVarInt(out, json.length);
            out.writeBytes(json);
        } catch (Throwable e) {
            LOGGER.error("weird", e);
        }
        LOGGER.info("writing {} bytes", out.readableBytes());
    }

    @Override
    protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) {
        // Unlike what we send, which has VarInt lengths, the relay always uses a single unsigned byte
        int size = in.getUnsignedByte(in.readerIndex());
        if (in.readableBytes() >= size + 1) {
            in.skipBytes(1);
            if (size == 0) {
                return;
            }
            var buf = new byte[size];
            in.readBytes(buf);
            var json = gson.fromJson(new String(buf, StandardCharsets.UTF_8), JsonObject.class);
            switch (json.get("kind").getAsString()) {
                case "domain_assignment_complete":
                    out.add(gson.fromJson(json, DomainAssignmentCompleteMessageClientbound.class));
                    break;
                case "request_message_broadcast":
                    out.add(gson.fromJson(json, RequestMessageBroadcastMessageClientbound.class));
                    break;
                case "has_capabilities":
                    out.add(gson.fromJson(json, HasCapabilitiesMessageClientbound.class));
                    break;
                case "ticket_registered":
                    out.add(gson.fromJson(json, TicketRegisteredMessageClientbound.class));
                    break;
                case "unknown_message":
                    out.add(gson.fromJson(json, UnknownMessageMessageClientbound.class));
                    break;
                default:
                    throw new RuntimeException("Invalid message type!");
            }
        }
    }

    private static ByteBuf writeVarInt(ByteBuf buf, int value) {
        while ((value & 0xffffff80) != 0) {
            buf.writeByte(value & 0x7F | 0x80);
            value >>>= 7;
        }

        buf.writeByte(value);
        return buf;
    }
}
