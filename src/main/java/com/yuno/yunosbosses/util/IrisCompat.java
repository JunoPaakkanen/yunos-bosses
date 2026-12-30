package com.yuno.yunosbosses.util;

import net.fabricmc.loader.api.FabricLoader;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Optional runtime compatibility bridge for Iris Shaders without requiring a compile-time dependency.
 */
public final class IrisCompat {

    private static boolean initialized = false;
    private static MethodHandle isRenderingShadowPassHandle = null;

    private IrisCompat() {}

    /**
     * Returns true when Iris Shaders is installed and currently executing its shadow pass.
     */
    public static boolean isRenderingShadowPass() {
        if (!initialized) {
            init();
        }
        MethodHandle handle = isRenderingShadowPassHandle;
        if (handle == null) {
            return false;
        }
        try {
            return (boolean) handle.invokeExact();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void init() {
        initialized = true;
        if (!FabricLoader.getInstance().isModLoaded("iris")) {
            return;
        }

        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        try {
            Class<?> irisApiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            MethodHandle getInstance = lookup.findStatic(irisApiClass, "getInstance", MethodType.methodType(irisApiClass));
            Object irisApiInstance = getInstance.invoke();
            if (irisApiInstance != null) {
                isRenderingShadowPassHandle = lookup
                        .findVirtual(irisApiClass, "isRenderingShadowPass", MethodType.methodType(boolean.class))
                        .bindTo(irisApiInstance);
                return;
            }
        } catch (Throwable ignored) {
            // Fall through to ShadowRenderingState fallback
        }

        try {
            Class<?> shadowStateClass = Class.forName("net.irisshaders.iris.shadows.ShadowRenderingState");
            isRenderingShadowPassHandle = lookup.findStatic(
                    shadowStateClass,
                    "areShadowsCurrentlyBeingRendered",
                    MethodType.methodType(boolean.class)
            );
        } catch (Throwable ignored) {
            isRenderingShadowPassHandle = null;
        }
    }
}
