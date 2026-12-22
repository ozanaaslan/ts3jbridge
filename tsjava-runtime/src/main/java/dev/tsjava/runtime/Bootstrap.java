package dev.tsjava.runtime;

import java.nio.file.Path;

/**
 * Called by the native plugin through JNI. Signatures here are part of the
 * native/Java contract (see native/src/jvm_host.cpp).
 */
public final class Bootstrap {

    private static volatile TsJavaRuntime runtime;

    private Bootstrap() {}

    /** @return true if the runtime started; on false the native side reports the error. */
    public static boolean start(String baseDir, String platform, String nativeVersion) {
        try {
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
