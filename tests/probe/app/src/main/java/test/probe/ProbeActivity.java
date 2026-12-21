package test.probe;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.location.OnNmeaMessageListener;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.telephony.CellInfo;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;
import android.os.Build;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executor;

/** Plain app (no LSPosed scope) that reads every location clue an app SDK would use. */
public class ProbeActivity extends Activity {
    private final List<Runnable> cleanup = new java.util.ArrayList<>();
    private String summary = "";

    private void stopSampling() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        for (Runnable action : cleanup) {
            try { action.run(); } catch (RuntimeException ignored) { }
        }
        cleanup.clear();
    }

    @Override protected void onStop() {
        if (running) {
            stopSampling();
            view.setText("检测已暂停，请重新检测");
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        stopSampling();
        super.onDestroy();
    }
    private static final String PI_ACTION = "test.probe.LOCATION";
    private final Map<String, String> results = new TreeMap<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int generation;
    private TextView view;
    private int gnssCallbacks, nmeaCount, measurementCount, navCount, bleResults;
    private final java.util.Set<String> bleDevices = new java.util.TreeSet<>();

    private String measurementSample = "";
    private String gnssSummary = "无回调", nmeaSample = "";
    private boolean running;
    private static String[] permissions() {
        List<String> list = new java.util.ArrayList<>(List.of(
            android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION,
            android.Manifest.permission.READ_PHONE_STATE,
            android.Manifest.permission.BLUETOOTH_SCAN));
        if (Build.VERSION.SDK_INT >= 33) list.add(android.Manifest.permission.NEARBY_WIFI_DEVICES);
        return list.toArray(new String[0]);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        getWindow().setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                    | android.view.WindowInsets.Type.displayCutout());
            v.setPadding(pad + bars.left, pad + bars.top, pad + bars.right, pad + bars.bottom);
            return insets;
        });
        LinearLayout bar = new LinearLayout(this);
        Button copy = new Button(this);
        copy.setText("复制脱敏摘要");
        copy.setOnClickListener(v -> {
            if (summary.isEmpty()) { Toast.makeText(this, "请先完成检测", Toast.LENGTH_SHORT).show(); return; }
            getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("GeoProbe", summary));
            Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show();
        });
        Button again = new Button(this);
        again.setText("重新检测");
        again.setOnClickListener(v -> { if (!running) run(); });
        bar.addView(copy);
        bar.addView(again);
        root.addView(bar);
        view = new TextView(this);
        view.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(view);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        java.util.List<String> missing = new java.util.ArrayList<>();
        for (String p : permissions()) if (checkSelfPermission(p) != android.content.pm.PackageManager.PERMISSION_GRANTED) missing.add(p);
        if (missing.isEmpty()) run();
        else requestPermissions(missing.toArray(new String[0]), 1);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(code, perms, grants);
        run();
    }

    private static String label(String key) {
        if (key.startsWith("wifi.capabilities.")) return "网络属性";
        return switch (key) {
            case "device" -> "设备";
            case "permissionsDenied" -> "未授权权限";
            case "gnss" -> "卫星状态";
            case "gnssRaw" -> "原始测量";
            case "nmea" -> "NMEA 报文";
            case "wifi.scan", "ble.scan" -> "扫描结果";
            case "wifi.connection" -> "当前连接";
            case "wifi.networkCallback" -> "网络回调";
            case "cell.callback" -> "小区回调";
            case "cell.requestUpdate" -> "主动刷新";
            case "cell.serviceStateCallback" -> "服务状态回调";
            case "cell.getAllCellInfo" -> "全部小区";
            case "cell.getCellLocation" -> "小区位置";
            case "cell.getServiceState" -> "服务状态";
            case "detect.geoshiftGet" -> "模块查询";
            default -> key.substring(key.lastIndexOf('.') + 1);
        };
    }

    private static String loc(Location l) {
        if (l == null) return "null";
        return String.format(java.util.Locale.US, "%.6f,%.6f provider=%s mock=%s acc=%.1f alt=%s spd=%s brg=%s", l.getLatitude(), l.getLongitude(), l.getProvider(), l.isMock(),
                l.getAccuracy(), l.hasAltitude() ? String.format(java.util.Locale.US, "%.1f", l.getAltitude()) : "-",
                l.hasSpeed() ? String.format(java.util.Locale.US, "%.2f", l.getSpeed()) : "-", l.hasBearing() ? String.valueOf(l.getBearing()) : "-");
    }

    private void put(String key, String value) {
        if (running) results.put(key, value);
    }

    private static String wifiInfo(WifiInfo info) {
        if (info == null) return "null (details withheld)";
        String value = "ssid=" + info.getSSID() + " bssid=" + info.getBSSID()
                + " frequency=" + info.getFrequency() + " rssi=" + info.getRssi()
                + " standard=" + info.getWifiStandard() + " networkId=" + info.getNetworkId()
                + " passpoint=" + info.getPasspointFqdn() + " provider=" + info.getPasspointProviderFriendlyName();
        if (android.os.Build.VERSION.SDK_INT >= 33)
            value += " mld=" + info.getApMldMacAddress() + " mloLinks=" + info.getAffiliatedMloLinks();
        return value;
    }

    @SuppressWarnings({"MissingPermission", "deprecation", "UnspecifiedRegisterReceiverFlag"})
    private void run() {
        stopSampling();
        results.clear();
        gnssCallbacks = nmeaCount = measurementCount = navCount = bleResults = 0;
        bleDevices.clear();
        gnssSummary = "无回调";
        measurementSample = nmeaSample = summary = "";
        running = true;
        final int session = ++generation;
        Executor main = task -> handler.post(() -> {
            if (running && session == generation) task.run();
        });
        StringBuilder denied = new StringBuilder();
        for (String p : permissions()) if (checkSelfPermission(p) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            denied.append(p.substring(p.lastIndexOf('.') + 1)).append(' ');
        put("0.device", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + " Android " + android.os.Build.VERSION.RELEASE
                + " " + android.os.Build.DISPLAY);
        put("0.permissionsDenied", denied.length() == 0 ? "none" : denied.toString().trim());
        LocationManager lm = getSystemService(LocationManager.class);
        for (String p : new String[]{"gps", "network", "fused", "passive"}) {
            try { put("1.last." + p, loc(lm.getLastKnownLocation(p))); } catch (Throwable e) { put("1.last." + p, "ERR " + e); }
        }
        for (String p : new String[]{"gps", "network", "fused"}) {
            final String key = "2.listener." + p;
            put(key, "no callback");
            try {
                LocationListener listener = l -> { if (session == generation) put(key, loc(l)); };
                lm.requestLocationUpdates(p, 500, 0, listener, Looper.getMainLooper());
                cleanup.add(() -> lm.removeUpdates(listener));
            } catch (Throwable e) { put(key, "ERR " + e); }
        }
        put("3.current.gps", "no callback");
        android.os.CancellationSignal cancellation = new android.os.CancellationSignal();
        cleanup.add(cancellation::cancel);
        try { lm.getCurrentLocation("gps", cancellation, main, l -> put("3.current.gps", loc(l))); } catch (Throwable e) { put("3.current.gps", "ERR " + e); }
        put("4.pendingIntent.gps", "no callback");
        try {
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    Location l = Build.VERSION.SDK_INT >= 33
                            ? i.getParcelableExtra(LocationManager.KEY_LOCATION_CHANGED, Location.class)
                            : i.getParcelableExtra(LocationManager.KEY_LOCATION_CHANGED);
                    if (l != null) put("4.pendingIntent.gps", loc(l));
                }
            };
            IntentFilter filter = new IntentFilter(PI_ACTION);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(receiver, filter, "test.probe.INTERNAL", handler); // API 31–32 use a signature permission.
            cleanup.add(() -> unregisterReceiver(receiver));
            PendingIntent pi = PendingIntent.getBroadcast(this, 1, new Intent(PI_ACTION).setPackage(getPackageName()),
                    PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            cleanup.add(pi::cancel);
            lm.requestLocationUpdates("gps", 500, 0, pi);
            cleanup.add(() -> lm.removeUpdates(pi));
        } catch (Throwable e) { put("4.pendingIntent.gps", "ERR " + e); }
        try {
            GnssStatus.Callback status = new GnssStatus.Callback() {
                @Override public void onSatelliteStatusChanged(GnssStatus s) {
                    gnssCallbacks++;
                    int used = 0;
                    for (int i = 0; i < s.getSatelliteCount(); i++) if (s.usedInFix(i)) used++;
                    gnssSummary = "sats=" + s.getSatelliteCount() + " used=" + used + " firstSvid=" + (s.getSatelliteCount() > 0 ? s.getSvid(0) : -1)
                            + " firstCn0=" + (s.getSatelliteCount() > 0 ? s.getCn0DbHz(0) : -1);
                }
            };
            lm.registerGnssStatusCallback(main, status);
            cleanup.add(() -> lm.unregisterGnssStatusCallback(status));
            OnNmeaMessageListener nmea = (msg, ts) -> {
                nmeaCount++;
                if (msg.contains("GGA") || nmeaSample.isEmpty()) nmeaSample = msg.trim();
            };
            lm.addNmeaListener(main, nmea);
            cleanup.add(() -> lm.removeNmeaListener(nmea));
        } catch (Throwable e) { put("5.gnss", "ERR " + e); }
        try {
            android.location.GnssMeasurementsEvent.Callback measurements = new android.location.GnssMeasurementsEvent.Callback() {
                @Override public void onGnssMeasurementsReceived(android.location.GnssMeasurementsEvent e) {
                    measurementCount++;
                    measurementSample = "n=" + e.getMeasurements().size() + " clockBias=" + e.getClock().getFullBiasNanos();
                }
            };
            lm.registerGnssMeasurementsCallback(main, measurements);
            cleanup.add(() -> lm.unregisterGnssMeasurementsCallback(measurements));
            android.location.GnssNavigationMessage.Callback navigation = new android.location.GnssNavigationMessage.Callback() {
                @Override public void onGnssNavigationMessageReceived(android.location.GnssNavigationMessage m) { navCount++; }
            };
            lm.registerGnssNavigationMessageCallback(main, navigation);
            cleanup.add(() -> lm.unregisterGnssNavigationMessageCallback(navigation));
        } catch (Throwable e) { put("5.gnssRaw", "ERR " + e); }

        // Bluetooth LE scan: beacons nearby are a location clue for SDKs.
        try {
            android.bluetooth.le.BluetoothLeScanner scanner = getSystemService(android.bluetooth.BluetoothManager.class).getAdapter().getBluetoothLeScanner();
            android.bluetooth.le.ScanCallback bleCallback = new android.bluetooth.le.ScanCallback() {
                @Override public void onScanResult(int type, android.bluetooth.le.ScanResult r) { if (!running || session != generation) return; bleResults++; bleDevices.add(r.getDevice().getAddress()); }
                @Override public void onBatchScanResults(List<android.bluetooth.le.ScanResult> rs) { for (android.bluetooth.le.ScanResult r : rs) onScanResult(0, r); }
                @Override public void onScanFailed(int code) { if (session == generation) put("11.ble.scan", "FAILED " + code); }
            };
            if (scanner == null) put("11.ble.scan", "no scanner (Bluetooth off?)");
            else {
                scanner.startScan(bleCallback);
                cleanup.add(() -> scanner.stopScan(bleCallback));
            }
        } catch (Throwable e) { put("11.ble.scan", "ERR " + e); }

        // Detection test: can an ordinary app find Geoshift through its command channel?
        try {
            Bundle probe = new Bundle();
            lm.sendExtraCommand("geoshift", "GET", probe);
            put("12.detect.geoshiftGet", probe.isEmpty() ? "hidden (no reply)" : "VISIBLE keys=" + probe.keySet());
        } catch (Throwable e) { put("12.detect.geoshiftGet", "hidden (" + e.getClass().getSimpleName() + ")"); }
        WifiManager wifi = getSystemService(WifiManager.class);
        try { wifi.startScan(); } catch (Throwable ignored) {}
        TelephonyManager tm = getSystemService(TelephonyManager.class);
        put("8.cell.callback", "no callback");
        try {
            CellCallback cell = new CellCallback();
            tm.registerTelephonyCallback(main, cell);
            cleanup.add(() -> tm.unregisterTelephonyCallback(cell));
        } catch (Throwable e) { put("8.cell.callback", "ERR " + e); }
        put("8.cell.requestUpdate", "no callback");
        try {
            tm.requestCellInfoUpdate(main, new TelephonyManager.CellInfoCallback() {
                @Override public void onCellInfo(List<CellInfo> cells) { put("8.cell.requestUpdate", cells(cells)); }
            });
        } catch (Throwable e) { put("8.cell.requestUpdate", "ERR " + e); }

        put("7.wifi.networkCallback", "no callback");
        try {
            android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
            android.net.ConnectivityManager.NetworkCallback callback = new android.net.ConnectivityManager.NetworkCallback(android.net.ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
                        @Override public void onCapabilitiesChanged(android.net.Network n, android.net.NetworkCapabilities nc) {
                            if (session != generation) return;
                            Object info = nc.getTransportInfo();
                            if (info instanceof WifiInfo) put("7.wifi.networkCallback", wifiInfo((WifiInfo) info));
                            else put("7.wifi.networkCallback", "transportInfo=" + info);
                        }
                    };
            cm.registerNetworkCallback(new android.net.NetworkRequest.Builder().addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI).build(), callback, handler);
            cleanup.add(() -> cm.unregisterNetworkCallback(callback));
        } catch (Throwable e) { put("7.wifi.networkCallback", "ERR " + e); }
        handler.postDelayed(() -> finish(lm, wifi, tm), 15000);
        view.setText(R.string.sampling);
    }

    private class CellCallback extends TelephonyCallback implements TelephonyCallback.CellInfoListener, TelephonyCallback.ServiceStateListener {
        @Override public void onCellInfoChanged(List<CellInfo> cells) { put("8.cell.callback", cells(cells)); }
        @Override public void onServiceStateChanged(android.telephony.ServiceState state) { put("8.cell.serviceStateCallback", serviceCells(state)); }
    }

    private static String serviceCells(android.telephony.ServiceState state) {
        if (state == null) return "null";
        StringBuilder b = new StringBuilder();
        try { b.append("op=").append(state.getOperatorNumeric()); }
        catch (SecurityException denied) { return "权限不足"; }
        for (android.telephony.NetworkRegistrationInfo n : state.getNetworkRegistrationInfoList()) {
            if (n.getCellIdentity() != null) b.append(" | ").append(n.getCellIdentity().toString().replaceAll("\\s+", " "));
        }
        return b.length() > 400 ? b.substring(0, 400) : b.toString();
    }

    private static String cells(List<CellInfo> cells) {
        if (cells == null) return "null";
        StringBuilder b = new StringBuilder("count=" + cells.size());
        for (CellInfo c : cells) b.append(" | ").append(c.getCellIdentity().toString().replaceAll("\\s+", " "))
                .append(" dbm=").append(c.getCellSignalStrength().getDbm()).append(" level=").append(c.getCellSignalStrength().getLevel());
        return b.length() > 400 ? b.substring(0, 400) : b.toString();
    }

    @SuppressWarnings({"MissingPermission", "deprecation", "UnspecifiedRegisterReceiverFlag"})
    private void finish(LocationManager lm, WifiManager wifi, TelephonyManager tm) {
        if (!results.containsKey("5.gnss")) put("5.gnss", "callbacks=" + gnssCallbacks + " " + gnssSummary);
        put("6.nmea", "count=" + nmeaCount + " sample=" + nmeaSample);
        if (!results.containsKey("11.ble.scan")) {
            put("11.ble.scan", "results=" + bleResults + " devices=" + bleDevices.size() + " " + bleDevices);
        }
        if (!results.containsKey("5.gnssRaw")) put("5.gnssRaw", "measurements=" + measurementCount + " " + measurementSample + " navMessages=" + navCount);
        try {
            List<ScanResult> scans = wifi.getScanResults();
            StringBuilder b = new StringBuilder("count=" + scans.size());
            for (ScanResult r : scans) b.append(" | ").append(r.SSID).append(" ").append(r.BSSID)
                    .append(" frequency=").append(r.frequency).append(" rssi=").append(r.level).append(" timestamp=").append(r.timestamp);
            put("7.wifi.scan", b.toString());
        } catch (Throwable e) { put("7.wifi.scan", "ERR " + e); }
        try {
            WifiInfo info = wifi.getConnectionInfo();
            put("7.wifi.connection", wifiInfo(info));
        } catch (Throwable e) { put("7.wifi.connection", "ERR " + e); }
        try {
            android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
            for (android.net.Network network : cm.getAllNetworks()) {
                android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(network);
                if (nc == null || !nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) continue;
                Object info = nc.getTransportInfo();
                put("7.wifi.capabilities." + network, info instanceof WifiInfo ? wifiInfo((WifiInfo) info) : "transportInfo=" + info);
            }
        } catch (Throwable e) { put("7.wifi.capabilities", "ERR " + e); }
        try { put("8.cell.getAllCellInfo", cells(tm.getAllCellInfo())); } catch (Throwable e) { put("8.cell.getAllCellInfo", "ERR " + e); }
        try { put("8.cell.getCellLocation", String.valueOf(tm.getCellLocation())); } catch (Throwable e) { put("8.cell.getCellLocation", "ERR " + e); }
        try { put("8.cell.getServiceState", serviceCells(tm.getServiceState())); } catch (Throwable e) { put("8.cell.getServiceState", "ERR " + e); }
        for (String p : new String[]{"gps", "network", "fused"}) {
            try { put("9.lastAfter." + p, loc(lm.getLastKnownLocation(p))); } catch (Throwable e) { put("9.lastAfter." + p, "ERR " + e); }
        }
        stopSampling();
        String[] groups = {"设备与权限", "缓存位置", "连续定位", "单次定位", "广播定位", "卫星", "卫星报文", "无线网络", "基站", "检测后位置", "", "蓝牙", "模块响应"};
        StringBuilder all = new StringBuilder("详细报告含位置与设备信息，仅在本机查看。\n");
        StringBuilder safe = new StringBuilder("GeoProbe · 检测摘要\n");
        for (int group = 0; group < groups.length; group++) {
            if (groups[group].isEmpty()) continue;
            String title = "\n【" + groups[group] + "】\n";
            all.append(title);
            safe.append(title);
            for (Map.Entry<String, String> entry : results.entrySet()) {
                if (!entry.getKey().startsWith(group + ".")) continue;
                String key = entry.getKey().substring(entry.getKey().indexOf('.') + 1);
                String value = entry.getValue();
                all.append(label(key)).append(" · ").append(value.equals("no callback") ? "无回调" : value.equals("none") ? "无" : value).append('\n');
                String status = value.startsWith("ERR") || value.startsWith("FAILED") ? "调用失败"
                        : value.equals("no callback") || value.equals("null") || value.startsWith("no scanner")
                        || value.startsWith("results=0 ") || value.startsWith("measurements=0 ") || value.startsWith("callbacks=0 ") || value.startsWith("count=0 ") ? "无数据"
                        : value.equals("权限不足") ? value
                        : key.equals("permissionsDenied") ? ("none".equals(value) ? "均已授权" : "部分未授权")
                        : "已返回";
                safe.append(label(key))
                        .append(" · ").append(status).append('\n');
            }
        }
        summary = safe.toString();
        view.setText(all);
        view.setScrollY(0);
    }
}
