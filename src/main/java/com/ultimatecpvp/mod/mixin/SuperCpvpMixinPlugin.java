package com.ultimatecpvp.mod.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Universal Mixin config plugin for Minecraft 26.1.x and 26.x.
 * Activates {@code ServerGamePacketListenerPunchMixin} on 26.3+ and
 * {@code ServerGamePacketListenerSwingMixin} on 26.1.x..26.2 without loading game classes early.
 */
public final class SuperCpvpMixinPlugin implements IMixinConfigPlugin {
    private boolean is26_3Plus;

    @Override
    public void onLoad(String mixinPackage) {
        this.is26_3Plus = hasClassResource("net/minecraft/network/protocol/game/ServerboundPunchPacket");
    }

    private static boolean hasClassResource(String internalName) {
        String resource = internalName + ".class";
        ClassLoader cl = SuperCpvpMixinPlugin.class.getClassLoader();
        if (cl != null && cl.getResource(resource) != null) {
            return true;
        }
        ClassLoader ctx = Thread.currentThread().getContextClassLoader();
        if (ctx != null && ctx.getResource(resource) != null) {
            return true;
        }
        try {
            Class<?> svcCls = Class.forName("org.spongepowered.asm.service.MixinService");
            Object svc = svcCls.getMethod("getService").invoke(null);
            Object is = svc.getClass().getMethod("getResourceAsStream", String.class).invoke(svc, resource);
            if (is instanceof java.io.InputStream stream) {
                try { stream.close(); } catch (Throwable ignored) {}
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        String simple = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
        if ("ServerGamePacketListenerPunchMixin".equals(simple)) {
            return is26_3Plus;
        }
        if ("ServerGamePacketListenerSwingMixin".equals(simple)) {
            return !is26_3Plus;
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
