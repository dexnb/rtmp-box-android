package com.dexnb.rtmpbox;

/**
 * Thin bridge to the embedded rtmp-cpp server. All methods are safe to call
 * from the UI thread; the native side uses its own mutex and server threads.
 */
public final class RtmpServer {
	static {
		System.loadLibrary("rtmpbox");
	}

	private RtmpServer() {}

	public static native boolean start(int port);

	public static native void stop();

	public static native boolean isRunning();

	public static native int publisherCount();

	/** @return the port the running server is bound to, or 0 when stopped. */
	public static native int activePort();
}
