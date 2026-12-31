package com.dexnb.rtmpbox;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

/**
 * Foreground marker for the local RTMP server.
 *
 * The native server itself is owned by MainActivity/the process. This service
 * exists so Android keeps the process alive while the screen is off or another
 * app (for example OBS) is in front. It also gives the user a visible stop
 * control. Swiping the app away stops the server through onTaskRemoved().
 */
public class RtmpServerService extends Service {
	private static final String CHANNEL_ID = "rtmpbox_server";
	private static final int NOTIFICATION_ID = 19350;
	public static final String ACTION_STOP = "com.dexnb.rtmpbox.action.STOP";

	public static void start(Context context) {
		Intent intent = new Intent(context, RtmpServerService.class);
		ContextCompat.startForegroundService(context, intent);
	}

	public static void stop(Context context) {
		context.stopService(new Intent(context, RtmpServerService.class));
	}

	@Override
	public void onCreate() {
		super.onCreate();
		createChannel();
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		if (intent != null && ACTION_STOP.equals(intent.getAction())) {
			RtmpServer.stop();
			ServiceCompat.stopForeground(this,
						     ServiceCompat.STOP_FOREGROUND_REMOVE);
			stopSelf();
			return START_NOT_STICKY;
		}

		Notification notification = buildNotification();
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
			ServiceCompat.startForeground(
				this, NOTIFICATION_ID, notification,
				ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
		} else {
			startForeground(NOTIFICATION_ID, notification);
		}
		return START_NOT_STICKY;
	}

	@Override
	public void onTaskRemoved(Intent rootIntent) {
		RtmpServer.stop();
		ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
		stopSelf();
		super.onTaskRemoved(rootIntent);
	}

	@Nullable
	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}

	private void createChannel() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O)
			return;
		NotificationManager manager =
			(NotificationManager)getSystemService(Context.NOTIFICATION_SERVICE);
		if (manager == null)
			return;
		NotificationChannel channel = new NotificationChannel(
			CHANNEL_ID, "RTMP 服务", NotificationManager.IMPORTANCE_LOW);
		channel.setDescription("本地 RTMP 服务运行状态");
		channel.setShowBadge(false);
		manager.createNotificationChannel(channel);
	}

	private Notification buildNotification() {
		int flags = PendingIntent.FLAG_UPDATE_CURRENT;
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
			flags |= PendingIntent.FLAG_IMMUTABLE;

		Intent open = new Intent(this, MainActivity.class);
		open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP |
			      Intent.FLAG_ACTIVITY_CLEAR_TOP);
		PendingIntent openIntent =
			PendingIntent.getActivity(this, 0, open, flags);

		Intent stop = new Intent(this, RtmpServerService.class)
				      .setAction(ACTION_STOP);
		PendingIntent stopIntent =
			PendingIntent.getService(this, 1, stop, flags);

		return new NotificationCompat.Builder(this, CHANNEL_ID)
			.setSmallIcon(R.drawable.ic_stat_rtmp)
			.setContentTitle("RTMP 服务运行中")
			.setContentText("点击查看推流与观看地址")
			.setContentIntent(openIntent)
			.addAction(android.R.drawable.ic_media_pause,
				   "停止服务", stopIntent)
			.setOngoing(true)
			.setOnlyAlertOnce(true)
			.setCategory(NotificationCompat.CATEGORY_SERVICE)
			.setPriority(NotificationCompat.PRIORITY_LOW)
			.build();
	}
}
