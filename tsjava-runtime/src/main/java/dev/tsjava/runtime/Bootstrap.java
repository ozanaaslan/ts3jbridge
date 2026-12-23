package dev.tsjava.runtime;

import java.nio.file.Path;

/**
 * Called by the native plugin through JNI. Signatures here are part of the
 * native/Java contract (see native/src/jvm_host.cpp).
 */
public final class Bootstrap {

    private static volatile TsJavaRuntime runtime;

    private Bootstrap() {}

    /**
     * Before any AWT class loads: Swing inside the client draws without Direct3D. With D3D on, the
     * Windows look reads its cached skins back from the graphics card pixel by pixel, which kept
     * the module manager grey for half a minute. A {@code -Dsun.java2d.d3d=...} in jvm.options wins.
     */
    static void configureJava2d() {
        if (System.getProperty("sun.java2d.d3d") == null) {
            System.setProperty("sun.java2d.d3d", "false");
        }
        if (System.getProperty("sun.awt.noerasebackground") == null) {
            System.setProperty("sun.awt.noerasebackground", "true"); // no empty panels while a window changes its size
        }
    }

    /** @return true if the runtime started; on false the native side reports the error. */
    public static boolean start(String baseDir, String platform, String nativeVersion) {
        try {
            configureJava2d();
            TsJavaRuntime rt = new TsJavaRuntime(Path.of(baseDir), platform, nativeVersion);
            runtime = rt;
            rt.start();
            return true;
        } catch (Throwable t) {
            TsJavaRuntime rt = runtime;
            runtime = null;
            if (rt != null) {
                rt.logger().error("Runtime failed to start", t);
                rt.shutdown();
            } else {
                t.printStackTrace();
            }
            return false;
        }
    }

    public static void shutdown() {
        TsJavaRuntime rt = runtime;
        runtime = null;
        if (rt != null) {
            rt.shutdown();
        }
    }

    /** The running runtime, or null while stopped. */
    public static TsJavaRuntime runtime() {
        return runtime;
    }
}
