package com.dexnb.rtmpbox;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.dexnb.rtmpbox.databinding.ActivityMainBinding;
import com.dexnb.rtmpbox.databinding.ItemAddressBinding;

import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends AppCompatActivity {
	private static final String TAG = "RtmpBox";
	private static final String PREFS = "rtmpbox";
	private static final String PREF_PORT = "port";
	private static final int DEFAULT_PORT = 1935;
	private static final long POLL_INTERVAL_MS = 500L;
	private static final long PLAYER_RETRY_MS = 2000L;
	private static final int REQUEST_POST_NOTIFICATIONS = 42;
	private static final String STATE_FULLSCREEN = "fullscreen";

	private ActivityMainBinding binding;
	private LibVLC libVlc;
	private MediaPlayer mediaPlayer;
	private final Handler handler = new Handler(Looper.getMainLooper());

	private int port = DEFAULT_PORT;
	private boolean serverRunning = false;
	private boolean polling = false;
	private boolean playerRequested = false;
	private boolean playerAvailable = false;
	private long nextPlayerAttemptAt = 0L;
	private String serverError;
	private String lastHint;
	private boolean fullscreenMode = false;
	private OnBackPressedCallback fullscreenBackCallback;

	private final Runnable hideFullscreenHintRunnable = () -> {
		if (binding != null)
			binding.fullscreenHint.setVisibility(View.GONE);
	};

	private final Runnable pollRunnable = new Runnable() {
		@Override
		public void run() {
			if (!polling)
				return;
			pollServerState();
			handler.postDelayed(this, POLL_INTERVAL_MS);
		}
	};

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
		binding = ActivityMainBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());
		getWindow().addFlags(
			WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

		applySystemBarInsets();

		loadPort();
		initPlayer();
		bindButtons();
		startServerOnLaunch();
		renderAddresses();
		requestNotificationPermissionIfNeeded();
		startPolling();
		applyVideoFrameSize();

		fullscreenBackCallback = new OnBackPressedCallback(false) {
			@Override
			public void handleOnBackPressed() {
				if (fullscreenMode)
					exitFullscreen();
			}
		};
		getOnBackPressedDispatcher().addCallback(
			this, fullscreenBackCallback);

		final boolean restoreFullscreen =
			savedInstanceState != null &&
			savedInstanceState.getBoolean(STATE_FULLSCREEN, false);
		binding.videoFrame.post(() -> {
			if (restoreFullscreen)
				enterFullscreen();
			else
				binding.videoFrame.requestFocus();
		});
	}

	@Override
	protected void onResume() {
		super.onResume();
		renderAddresses();
		if (!fullscreenMode)
			applyVideoFrameSize();
		startPolling();
	}

	@Override
	protected void onPause() {
		stopPolling();
		pausePlayer();
		super.onPause();
	}

	@Override
	protected void onDestroy() {
		stopPolling();
		handler.removeCallbacks(hideFullscreenHintRunnable);
		if (mediaPlayer != null) {
			try {
				mediaPlayer.stop();
				mediaPlayer.detachViews();
			} catch (Throwable error) {
				Log.w(TAG, "Error detaching VLC player", error);
			}
			mediaPlayer.release();
			mediaPlayer = null;
		}
		if (libVlc != null) {
			libVlc.release();
			libVlc = null;
		}
		super.onDestroy();
	}

	@Override
	protected void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putBoolean(STATE_FULLSCREEN, fullscreenMode);
	}

	@Override
	public void onConfigurationChanged(Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		applyVideoFrameSize();
		ViewCompat.requestApplyInsets(binding.rootLayout);
	}

	private void applySystemBarInsets() {
		ViewCompat.setOnApplyWindowInsetsListener(
			binding.getRoot(), (view, insets) -> {
				if (fullscreenMode) {
					view.setPadding(0, 0, 0, 0);
					return insets;
				}
				Insets bars = insets.getInsets(
					WindowInsetsCompat.Type.systemBars() |
					WindowInsetsCompat.Type.displayCutout());
				view.setPadding(bars.left, bars.top, bars.right,
						bars.bottom);
				return insets;
			});
	}

	private void loadPort() {
		SharedPreferences prefs =
			getSharedPreferences(PREFS, MODE_PRIVATE);
		port = prefs.getInt(PREF_PORT, DEFAULT_PORT);
		if (port < 1024 || port > 65535)
			port = DEFAULT_PORT;
		binding.portButton.setText("修改端口（" + port + "）");
	}

	private void savePort() {
		getSharedPreferences(PREFS, MODE_PRIVATE)
			.edit()
			.putInt(PREF_PORT, port)
			.apply();
	}

	private void initPlayer() {
		try {
			ArrayList<String> args = new ArrayList<>();
			args.add("--no-video-title-show");
			args.add("--network-caching=250");
			args.add("--live-caching=250");
			args.add("--clock-jitter=0");
			args.add("--clock-synchro=0");
			libVlc = new LibVLC(this, args);
			mediaPlayer = new MediaPlayer(libVlc);
			mediaPlayer.attachViews(binding.videoLayout, null, false,
						false);
			mediaPlayer.setEventListener(event -> {
				if (event.type == MediaPlayer.Event.Playing) {
					runOnUiThread(() -> {
						if (!isDestroyed())
							showVideoHint(null);
					});
				} else if (event.type ==
					   MediaPlayer.Event.EncounteredError) {
					runOnUiThread(() -> {
						if (isDestroyed())
							return;
						playerRequested = false;
						nextPlayerAttemptAt =
							SystemClock.elapsedRealtime() +
							PLAYER_RETRY_MS;
						showVideoHint("播放失败，正在重试…");
					});
				}
			});
			playerAvailable = true;
		} catch (Throwable error) {
			Log.e(TAG, "Unable to initialize the in-app VLC player",
				  error);
			playerAvailable = false;
			showVideoHint("播放器初始化失败，仅提供服务");
		}
	}

	private void bindButtons() {
		binding.toggleServer.setOnClickListener(v -> toggleServer());
		binding.portButton.setOnClickListener(v -> showPortDialog());
		binding.refreshAddresses.setOnClickListener(
			v -> renderAddresses());
		binding.fullscreenButton.setOnClickListener(
			v -> enterFullscreen());
		View.OnClickListener videoClick = v -> toggleFullscreen();
		binding.videoFrame.setOnClickListener(videoClick);
		binding.videoLayout.setOnClickListener(videoClick);
	}

	private void toggleFullscreen() {
		if (fullscreenMode)
			exitFullscreen();
		else
			enterFullscreen();
	}

	private void enterFullscreen() {
		if (fullscreenMode)
			return;
		fullscreenMode = true;
		hideKeyboard();
		binding.header.setVisibility(View.GONE);
		binding.controlsScroll.setVisibility(View.GONE);

		ViewGroup.LayoutParams params =
			binding.videoFrame.getLayoutParams();
		params.width = ViewGroup.LayoutParams.MATCH_PARENT;
		params.height = 0;
		if (params instanceof LinearLayout.LayoutParams)
			((LinearLayout.LayoutParams)params).weight = 1f;
		binding.videoFrame.setLayoutParams(params);

		// A focus outline is helpful while navigating, but distracting while
		// watching a fullscreen stream.
		binding.videoFrame.setForeground(null);
		if (fullscreenBackCallback != null)
			fullscreenBackCallback.setEnabled(true);
		ViewCompat.requestApplyInsets(binding.rootLayout);

		WindowInsetsControllerCompat controller =
			WindowCompat.getInsetsController(
				getWindow(), getWindow().getDecorView());
		controller.setSystemBarsBehavior(
			WindowInsetsControllerCompat
				.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
		controller.hide(WindowInsetsCompat.Type.systemBars());

		showFullscreenHint();
		binding.videoFrame.requestFocus();
	}

	private void exitFullscreen() {
		if (!fullscreenMode)
			return;
		fullscreenMode = false;
		if (fullscreenBackCallback != null)
			fullscreenBackCallback.setEnabled(false);
		binding.header.setVisibility(View.VISIBLE);
		binding.controlsScroll.setVisibility(View.VISIBLE);
		applyVideoFrameSize();
		binding.videoFrame.setForeground(ContextCompat.getDrawable(
			this, R.drawable.fg_video_focus));
		ViewCompat.requestApplyInsets(binding.rootLayout);

		WindowInsetsControllerCompat controller =
			WindowCompat.getInsetsController(
				getWindow(), getWindow().getDecorView());
		controller.show(WindowInsetsCompat.Type.systemBars());

		hideFullscreenHint();
		binding.fullscreenButton.post(() -> {
			if (!fullscreenMode)
				binding.fullscreenButton.requestFocus();
		});
	}

	private void applyVideoFrameSize() {
		if (fullscreenMode || binding == null)
			return;
		ViewGroup.LayoutParams params =
			binding.videoFrame.getLayoutParams();
		params.width = ViewGroup.LayoutParams.MATCH_PARENT;
		params.height = videoHeightPx();
		if (params instanceof LinearLayout.LayoutParams)
			((LinearLayout.LayoutParams)params).weight = 0f;
		binding.videoFrame.setLayoutParams(params);
	}

	private int videoHeightPx() {
		DisplayMetrics metrics = getResources().getDisplayMetrics();
		if (getResources().getConfiguration().orientation ==
		    Configuration.ORIENTATION_LANDSCAPE) {
			int halfScreen =
				(int)(metrics.heightPixels * 0.5f);
			int maxHeight = (int)(320f * metrics.density);
			return Math.min(halfScreen, maxHeight);
		}
		return (int)(216f * metrics.density);
	}

	private void showFullscreenHint() {
		handler.removeCallbacks(hideFullscreenHintRunnable);
		binding.fullscreenHint.setVisibility(View.VISIBLE);
		handler.postDelayed(hideFullscreenHintRunnable, 3000L);
	}

	private void hideFullscreenHint() {
		handler.removeCallbacks(hideFullscreenHintRunnable);
		binding.fullscreenHint.setVisibility(View.GONE);
	}

	private void hideKeyboard() {
		InputMethodManager manager =
			(InputMethodManager)getSystemService(
				Context.INPUT_METHOD_SERVICE);
		if (manager == null)
			return;
		View focused = getCurrentFocus();
		manager.hideSoftInputFromWindow(
			focused != null ? focused.getWindowToken()
					: binding.rootLayout.getWindowToken(),
			0);
	}

	private void startServerOnLaunch() {
		boolean started;
		try {
			started = RtmpServer.isRunning() || RtmpServer.start(port);
		} catch (Throwable error) {
			Log.e(TAG, "Unable to start native RTMP server", error);
			started = false;
		}
		if (started) {
			serverRunning = true;
			serverError = null;
			int active = RtmpServer.activePort();
			if (active > 0 && active != port) {
				port = active;
				savePort();
			}
			ensureServiceRunning();
		} else {
			serverRunning = false;
			serverError = "端口 " + port + " 启动失败，可能被占用";
		}
		syncServerUi();
	}

	private void ensureServiceRunning() {
		try {
			RtmpServerService.start(this);
		} catch (Throwable error) {
			Log.w(TAG, "Unable to start foreground service", error);
		}
	}

	private void requestNotificationPermissionIfNeeded() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU)
			return;
		if (ContextCompat.checkSelfPermission(
			    this, Manifest.permission.POST_NOTIFICATIONS) ==
		    PackageManager.PERMISSION_GRANTED)
			return;
		ActivityCompat.requestPermissions(
			this,
			new String[] {Manifest.permission.POST_NOTIFICATIONS},
			REQUEST_POST_NOTIFICATIONS);
	}

	private void startPolling() {
		if (polling)
			return;
		polling = true;
		handler.removeCallbacks(pollRunnable);
		handler.post(pollRunnable);
	}

	private void stopPolling() {
		polling = false;
		handler.removeCallbacks(pollRunnable);
	}

	private void pollServerState() {
		boolean running;
		try {
			running = RtmpServer.isRunning();
		} catch (Throwable error) {
			Log.w(TAG, "Native server state unavailable", error);
			running = false;
		}
		if (running != serverRunning) {
			serverRunning = running;
			if (running) {
				serverError = null;
				int active = RtmpServer.activePort();
				if (active > 0 && active != port) {
					port = active;
					savePort();
					renderAddresses();
				}
			}
			syncServerUi();
		}
		if (!running) {
			stopPlayer(true);
			return;
		}
		int publishers;
		try {
			publishers = RtmpServer.publisherCount();
		} catch (Throwable error) {
			publishers = 0;
		}
		if (publishers > 0) {
			ensurePlayer();
		} else {
			stopPlayer(false);
		}
	}

	private void ensurePlayer() {
		if (!serverRunning || !playerAvailable || playerRequested)
			return;
		long now = SystemClock.elapsedRealtime();
		if (now < nextPlayerAttemptAt)
			return;
		if (libVlc == null || mediaPlayer == null)
			return;
		playerRequested = true;
		nextPlayerAttemptAt = 0L;
		showVideoHint("连接中…");
		try {
			Media media = new Media(
				libVlc,
				Uri.parse("rtmp://127.0.0.1:" + port +
					  "/live/play"));
			media.setHWDecoderEnabled(true, false);
			media.addOption(":network-caching=250");
			media.addOption(":live-caching=250");
			media.addOption(":clock-jitter=0");
			media.addOption(":clock-synchro=0");
			mediaPlayer.setMedia(media);
			media.release();
			mediaPlayer.play();
		} catch (Throwable error) {
			Log.w(TAG, "Unable to start playback", error);
			playerRequested = false;
			nextPlayerAttemptAt = now + PLAYER_RETRY_MS;
			showVideoHint("播放失败，正在重试…");
		}
	}

	private void stopPlayer(boolean serverStopped) {
		if (playerRequested) {
			playerRequested = false;
			if (mediaPlayer != null)
				mediaPlayer.stop();
		}
		nextPlayerAttemptAt = 0L;
		if (!playerAvailable) {
			showVideoHint("播放器初始化失败，仅提供服务");
		} else if (serverStopped) {
			showVideoHint("服务已停止");
		} else {
			showVideoHint("等待 OBS 推流…");
		}
	}

	private void pausePlayer() {
		if (playerRequested) {
			playerRequested = false;
			if (mediaPlayer != null)
				mediaPlayer.stop();
		}
		nextPlayerAttemptAt = 0L;
		if (!playerAvailable) {
			showVideoHint("播放器初始化失败，仅提供服务");
		} else if (serverRunning) {
			showVideoHint("已暂停；服务仍在运行");
		} else {
			showVideoHint("服务已停止");
		}
	}

	private void showVideoHint(String text) {
		if (text == null) {
			if (binding.videoHint.getVisibility() != View.GONE)
				binding.videoHint.setVisibility(View.GONE);
			lastHint = null;
			return;
		}
		if (binding.videoHint.getVisibility() != View.VISIBLE)
			binding.videoHint.setVisibility(View.VISIBLE);
		if (!text.equals(lastHint)) {
			binding.videoHint.setText(text);
			lastHint = text;
		}
	}

	private void toggleServer() {
		if (serverRunning) {
			try {
				RtmpServer.stop();
			} catch (Throwable error) {
				Log.w(TAG, "Unable to stop native server", error);
			}
			RtmpServerService.stop(this);
			serverRunning = false;
			serverError = null;
			stopPlayer(true);
			syncServerUi();
			return;
		}

		boolean started;
		try {
			started = RtmpServer.start(port);
		} catch (Throwable error) {
			Log.w(TAG, "Unable to start native server", error);
			started = false;
		}
		if (started) {
			serverRunning = true;
			serverError = null;
			ensureServiceRunning();
		} else {
			serverError = "端口 " + port + " 启动失败，可能被占用";
		}
		syncServerUi();
	}

	private void showPortDialog() {
		View content = getLayoutInflater().inflate(
			R.layout.dialog_port, null);
		final EditText input =
			content.findViewById(R.id.dialogPortInput);
		input.setText(String.valueOf(port));
		input.setSelection(input.getText().length());

		final AlertDialog dialog = new AlertDialog.Builder(this)
			.setTitle("修改端口")
			.setView(content)
			.setPositiveButton("应用", null)
			.setNegativeButton("取消", null)
			.create();

		dialog.setOnShowListener(ignored -> {
			Button apply = dialog.getButton(
				AlertDialog.BUTTON_POSITIVE);
			apply.setOnClickListener(v -> {
				String raw = input.getText().toString().trim();
				int newPort;
				try {
					newPort = Integer.parseInt(raw);
				} catch (NumberFormatException error) {
					newPort = -1;
				}
				if (newPort < 1024 || newPort > 65535) {
					input.setError("端口范围 1024–65535");
					return;
				}
				dialog.dismiss();
				applyPortValue(newPort);
			});
			input.requestFocus();
			if (dialog.getWindow() != null)
				dialog.getWindow().setSoftInputMode(
					WindowManager.LayoutParams
						.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
		});

		input.setOnEditorActionListener((v, actionId, event) -> {
			if (actionId != EditorInfo.IME_ACTION_DONE)
				return false;
			Button apply =
				dialog.getButton(AlertDialog.BUTTON_POSITIVE);
			if (apply != null && dialog.isShowing())
				apply.performClick();
			return true;
		});
		dialog.show();
	}

	private void applyPortValue(int newPort) {
		if (newPort < 1024 || newPort > 65535) {
			Toast.makeText(this, "端口范围 1024–65535",
				       Toast.LENGTH_SHORT)
				.show();
			return;
		}
		if (newPort == port)
			return;

		if (!serverRunning) {
			port = newPort;
			savePort();
			renderAddresses();
			syncServerUi();
			return;
		}

		final int oldPort = port;
		stopPlayer(false);
		try {
			RtmpServer.stop();
		} catch (Throwable error) {
			Log.w(TAG, "Unable to stop server for port change",
			      error);
		}
		boolean started;
		try {
			started = RtmpServer.start(newPort);
		} catch (Throwable error) {
			Log.w(TAG, "Unable to start server on new port", error);
			started = false;
		}
		if (started) {
			port = newPort;
			savePort();
			serverRunning = true;
			serverError = null;
			ensureServiceRunning();
		} else {
			boolean restored;
			try {
				restored = RtmpServer.start(oldPort);
			} catch (Throwable error) {
				restored = false;
			}
			serverRunning = restored;
			if (restored) {
				serverError = "端口 " + newPort + " 启动失败，已恢复 " +
					      oldPort;
				Toast.makeText(this,
					       serverError,
					       Toast.LENGTH_LONG)
					.show();
			} else {
				RtmpServerService.stop(this);
				serverError = "端口 " + newPort + " 与 " +
					      oldPort + " 均启动失败";
			}
		}
		renderAddresses();
		syncServerUi();
	}

	private void syncServerUi() {
		binding.portButton.setText("修改端口（" + port + "）");
		if (serverRunning) {
			binding.serverStatus.setText(
				"● RTMP 服务运行中 · 端口 " + port);
			binding.serverStatus.setTextColor(
				ContextCompat.getColor(this, R.color.success));
			binding.toggleServer.setText("停止服务");
		} else {
			binding.serverStatus.setText(
				serverError != null ? "● " + serverError
						    : "○ 服务已停止");
			binding.serverStatus.setTextColor(ContextCompat.getColor(
				this, serverError != null ? R.color.error
							  : R.color.textSecondary));
			binding.toggleServer.setText("启动服务");
		}
	}

	private void renderAddresses() {
		List<AddressEntry> entries = collectAddresses();
		binding.addressContainer.removeAllViews();
		boolean hasLan = false;
		for (AddressEntry entry : entries) {
			ItemAddressBinding item = ItemAddressBinding.inflate(
				getLayoutInflater(), binding.addressContainer,
				false);
			item.interfaceText.setText(entry.title);
			final String push = "rtmp://" + entry.ip + ":" + port +
					    "/live";
			final String play = "rtmp://" + entry.ip + ":" + port +
					    "/live/play";
			item.pushUrl.setText(push);
			item.playUrl.setText(play);
			item.copyPush.setOnClickListener(
				v -> copyToClipboard("推流地址", push));
			item.copyPlay.setOnClickListener(
				v -> copyToClipboard("观看地址", play));
			binding.addressContainer.addView(item.getRoot());
			if (!entry.loopback)
				hasLan = true;
		}
		binding.lanEmptyHint.setVisibility(
			hasLan ? View.GONE : View.VISIBLE);
	}

	private List<AddressEntry> collectAddresses() {
		List<AddressEntry> result = new ArrayList<>();
		result.add(new AddressEntry("本机 · 127.0.0.1", "127.0.0.1",
					    true));

		LinkedHashMap<String, String> lan = new LinkedHashMap<>();
		try {
			Enumeration<NetworkInterface> interfaces =
				NetworkInterface.getNetworkInterfaces();
			while (interfaces != null &&
			       interfaces.hasMoreElements()) {
				NetworkInterface networkInterface =
					interfaces.nextElement();
				if (!networkInterface.isUp() ||
				    networkInterface.isLoopback())
					continue;
				String name = networkInterface.getName();
				if (name == null)
					continue;
				String lower = name.toLowerCase(Locale.ROOT);
				if (isIgnoredInterface(lower))
					continue;
				for (InetAddress address :
				     Collections.list(
					     networkInterface.getInetAddresses())) {
					if (!(address instanceof Inet4Address))
						continue;
					if (address.isLoopbackAddress() ||
					    address.isLinkLocalAddress())
						continue;
					String ip = address.getHostAddress();
					if (ip == null || ip.isEmpty())
						continue;
					if (!lan.containsKey(ip))
						lan.put(ip, name);
				}
			}
		} catch (Exception error) {
			Log.w(TAG, "Unable to enumerate network interfaces",
			      error);
		}

		List<Map.Entry<String, String>> list =
			new ArrayList<>(lan.entrySet());
		Collections.sort(list, (left, right) -> Integer.compare(
			interfacePriority(left.getValue()),
			interfacePriority(right.getValue())));
		for (Map.Entry<String, String> entry : list) {
			result.add(new AddressEntry(
				"局域网 · " + entry.getValue() + " · " +
					entry.getKey(),
				entry.getKey(), false));
		}
		return result;
	}

	private static boolean isIgnoredInterface(String name) {
		return name.startsWith("rmnet") || name.startsWith("ccmni") ||
		       name.startsWith("pdp") || name.startsWith("wwan") ||
		       name.startsWith("tun") || name.startsWith("ppp") ||
		       name.startsWith("dummy") || name.startsWith("sit") ||
		       name.startsWith("ip6tnl") || name.startsWith("clat") ||
		       name.startsWith("v4-");
	}

	private static int interfacePriority(String name) {
		if (name.contains("wlan") || name.contains("wifi") ||
		    name.contains("swlan"))
			return 0;
		if (name.startsWith("ap"))
			return 1;
		if (name.startsWith("eth"))
			return 2;
		return 3;
	}

	private void copyToClipboard(String label, String text) {
		ClipboardManager clipboard =
			(ClipboardManager)getSystemService(
				Context.CLIPBOARD_SERVICE);
		if (clipboard == null)
			return;
		clipboard.setPrimaryClip(ClipData.newPlainText(label, text));
		Toast.makeText(this, "已复制" + label, Toast.LENGTH_SHORT).show();
	}

	private static final class AddressEntry {
		final String title;
		final String ip;
		final boolean loopback;

		AddressEntry(String title, String ip, boolean loopback) {
			this.title = title;
			this.ip = ip;
			this.loopback = loopback;
		}
	}
}
