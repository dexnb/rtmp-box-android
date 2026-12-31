/*
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * JNI bridge between RtmpServer.java and the embedded rtmp-cpp server.
 */

#include <android/log.h>
#include <jni.h>

#include <memory>
#include <mutex>
#include <string>

#include "rtmp_server.hpp"

namespace {

constexpr const char *kLogTag = "RtmpBox";

std::mutex g_mutex;
std::unique_ptr<rtmp::RTMPServer> g_server;
std::once_flag g_logger_once;

void initLogger()
{
	std::call_once(g_logger_once, []() {
		auto &logger = rtmp::Logger::getInstance();
		logger.setLevel(rtmp::LogLevel::INFO);
		logger.setOnLog([](const std::string &message,
				   const rtmp::LogLevel &level) {
			int priority = ANDROID_LOG_INFO;
			switch (level) {
			case rtmp::LogLevel::ERROR:
				priority = ANDROID_LOG_ERROR;
				break;
			case rtmp::LogLevel::WARN:
				priority = ANDROID_LOG_WARN;
				break;
			case rtmp::LogLevel::DEBUG:
				priority = ANDROID_LOG_DEBUG;
				break;
			default:
				priority = ANDROID_LOG_INFO;
				break;
			}
			__android_log_print(priority, kLogTag, "%s",
					    message.c_str());
			return true;
		});
	});
}

} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_dexnb_rtmpbox_RtmpServer_start(JNIEnv *, jclass, jint port)
{
	std::lock_guard<std::mutex> lock(g_mutex);
	initLogger();

	if (port <= 0 || port > 65535) {
		__android_log_print(ANDROID_LOG_ERROR, kLogTag,
				    "Invalid port: %d", (int)port);
		return JNI_FALSE;
	}
	if (g_server && g_server->isRunning())
		return JNI_TRUE;

	auto server = std::make_unique<rtmp::RTMPServer>((int)port, "0.0.0.0");
	server->enableRelay(true);
	server->enableGOPCache(true);
	server->setMaxPublishersPerStream(1);
	server->setMaxPlayersPerStream(64);
	server->setMaxTotalConnections(128);
	server->setConnectionTimeout(120);

	bool running = false;
	if (!server->start(running) || !running) {
		__android_log_print(ANDROID_LOG_ERROR, kLogTag,
				    "Failed to start RTMP server on port %d",
				    (int)port);
		return JNI_FALSE;
	}

	g_server = std::move(server);
	__android_log_print(ANDROID_LOG_INFO, kLogTag,
			    "RTMP server listening on 0.0.0.0:%d", (int)port);
	return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_dexnb_rtmpbox_RtmpServer_stop(JNIEnv *, jclass)
{
	std::lock_guard<std::mutex> lock(g_mutex);
	if (g_server) {
		g_server->stop();
		g_server.reset();
	}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_dexnb_rtmpbox_RtmpServer_isRunning(JNIEnv *, jclass)
{
	std::lock_guard<std::mutex> lock(g_mutex);
	return (g_server && g_server->isRunning()) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_dexnb_rtmpbox_RtmpServer_publisherCount(JNIEnv *, jclass)
{
	std::lock_guard<std::mutex> lock(g_mutex);
	if (!g_server || !g_server->isRunning())
		return 0;
	return (jint)g_server->getActivePublishers();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_dexnb_rtmpbox_RtmpServer_activePort(JNIEnv *, jclass)
{
	std::lock_guard<std::mutex> lock(g_mutex);
	if (!g_server || !g_server->isRunning())
		return 0;
	return (jint)g_server->getPort();
}
