#include "rtmp_server.hpp"

#include <chrono>
#include <cstdio>
#include <string>
#include <thread>

int main()
{
	rtmp::Logger::getInstance().setLevel(rtmp::LogLevel::INFO);
	rtmp::Logger::getInstance().setOnLog(
		[](const std::string &message, const rtmp::LogLevel &) {
			std::fprintf(stderr, "%s\n", message.c_str());
			std::fflush(stderr);
			return true;
		});

	rtmp::RTMPServer server(19350, "127.0.0.1");
	server.enableRelay(true);
	server.enableGOPCache(true);
	server.setMaxPublishersPerStream(1);
	server.setMaxPlayersPerStream(8);
	server.setConnectionTimeout(30);

	bool running = false;
	if (!server.start(running) || !running) {
		std::fprintf(stderr, "RTMP_SMOKE_FAILED\n");
		return 2;
	}
	std::fprintf(stderr, "RTMP_SMOKE_READY\n");
	std::fflush(stderr);

	std::this_thread::sleep_for(std::chrono::seconds(60));
	server.stop();
	return 0;
}
