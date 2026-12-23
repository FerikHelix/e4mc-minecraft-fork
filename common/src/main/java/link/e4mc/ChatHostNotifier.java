package link.e4mc;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

class ChatHostNotifier implements HostNotifier {
    @Override
    public void domainAssigned(String domain) {
        if (!Agnos.isClient()) {
            E4mcClient.LOGGER.warn("e4mc running on Dedicated Server; This works, but isn't recommended as e4mc is designed for short-lived LAN servers");
            return;
        }
        Component domainComponent = Mirror.literal(domain);
        if (Config.INSTANCE.hideDomainInChat.value()) {
            domainComponent = Mirror.translatable("text.e4mc_minecraft.hiddenDomain");
        }
        Component message = Mirror.append(
                Mirror.translatable(
                        "text.e4mc_minecraft.domainAssigned",
                        Mirror.withStyle(domainComponent, it -> it
                                .withClickEvent(Mirror.copyToClipboard(domain))
                                .withColor(ChatFormatting.GREEN)
                                .withHoverEvent(Mirror.showText(Mirror.translatable("chat.copy.click"))))
                ),
                Mirror.withStyle(Mirror.translatable("text.e4mc_minecraft.clickToStop"), it -> it
                        .withClickEvent(Mirror.runCommand("/e4mc stop"))
                        .withColor(ChatFormatting.GRAY))
        );
        Mirror.addMessage(message);
        if (E4mcClient.badurl) {
            Mirror.addMessage(Mirror.translatable("text.e4mc_minecraft.poisonpill.badurl"));
        }
    }

    @Override
    public void broadcast(String message) {
        if (Agnos.isClient()) {
            Mirror.addMessage(Mirror.literal(message));
        }
    }

    @Override
    public void relayLost() {
        if (Agnos.isClient()) {
            Mirror.addMessage(Mirror.translatable("text.e4mc_minecraft.relayLost"));
        }
    }

    @Override
    public void error() {
        if (Agnos.isClient()) {
            Mirror.addMessage(Mirror.translatable("text.e4mc_minecraft.error"));
        }
    }
}
