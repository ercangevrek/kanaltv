package com.kanalordu.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Environment;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Kumanda tuşları:
 *  OK / Enter        : listeyi aç / seçili kanalı oynat
 *  Yukarı / Aşağı    : (liste kapalıyken) önceki / sonraki kanal
 *  CH+ / CH-         : önceki / sonraki kanal
 *  Rakam tuşları     : kanal numarası ile geç
 *  Geri              : liste açıksa kapat, kapalıysa listeyi aç; listede iki kez geri = çıkış
 *  Menü              : ayarlar (liste adresi)
 */
public class MainActivity extends Activity {

    private static final String PREFS = "iptv";
    private static final String KEY_LAST = "last_index";
    private static final String KEY_URL = "playlist_url";
    private static final String SAVED_LIST = "liste.m3u";
    private static final int REQ_STORAGE = 7;

    private final Handler handler = new Handler();
    private final List<Channel> channels = new ArrayList<Channel>();

    private PlayerView playerView;
    private ExoPlayer player;
    private LinearLayout listPanel;
    private ListView listView;
    private ArrayAdapter<Channel> adapter;
    private TextView infoText;
    private TextView numberText;
    private ProgressBar spinner;

    private int current = -1;
    private int retryCount = 0;
    private long lastBackPress = 0;
    private String typedNumber = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUi();
        loadChannels();
    }

    // ------------------------------------------------------------------ Arayüz

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        // ExoPlayer (Media3): HLS, MPEG-TS, MP4 vb. yayınları dahili oynatıcıdan daha sağlam oynatır
        playerView = new PlayerView(this);
        playerView.setUseController(false);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        playerView.setKeepContentOnPlayerReset(true);
        playerView.setFocusable(true);
        root.addView(playerView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent("KanalTV/1.0")
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(20000);
        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(this).setDataSourceFactory(http))
                .build();
        playerView.setPlayer(player);

        spinner = new ProgressBar(this);
        spinner.setVisibility(View.GONE);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(dp(64), dp(64));
        slp.gravity = Gravity.CENTER;
        root.addView(spinner, slp);

        // Sol taraftaki kanal listesi paneli
        listPanel = new LinearLayout(this);
        listPanel.setOrientation(LinearLayout.VERTICAL);
        listPanel.setBackgroundColor(0xDD101010);
        listPanel.setPadding(dp(12), dp(16), dp(12), dp(12));

        TextView title = new TextView(this);
        title.setText(getString(R.string.app_name) + "  •  Kanallar");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(8), 0, 0, dp(10));
        listPanel.addView(title);

        listView = new ListView(this);
        listView.setSelector(new ColorDrawable(0xFFC8102E));
        listView.setDivider(new ColorDrawable(0x22FFFFFF));
        listView.setDividerHeight(1);
        listView.setItemsCanFocus(false);

        // Listenin en üstünde her zaman görünen "Liste yükle" satırı (Menü tuşu olmayan kumandalar için)
        TextView header = new TextView(this);
        header.setText("+  Liste yükle (USB / dosya / internet)");
        header.setTextColor(0xFF81D4FA);
        header.setTextSize(18);
        header.setPadding(dp(10), dp(12), dp(10), dp(12));
        listView.addHeaderView(header, null, true);

        adapter = new ArrayAdapter<Channel>(this, android.R.layout.simple_list_item_1, channels) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                Channel c = getItem(position);
                tv.setText((position + 1) + ".  " + c.name);
                tv.setTextColor(position == current ? 0xFFFFD54F : Color.WHITE);
                tv.setTextSize(20);
                tv.setPadding(dp(10), dp(10), dp(10), dp(10));
                return tv;
            }
        };
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                int index = pos - listView.getHeaderViewsCount();
                if (index < 0) {
                    showSettings();
                    return;
                }
                play(index);
                hideList();
            }
        });
        listPanel.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView hint = new TextView(this);
        hint.setText("OK: oynat   Sağ ok: listeyi kapat   Geri x2: çıkış");
        hint.setTextColor(0x99FFFFFF);
        hint.setTextSize(13);
        hint.setPadding(dp(8), dp(8), 0, 0);
        listPanel.addView(hint);

        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(380),
                ViewGroup.LayoutParams.MATCH_PARENT);
        plp.gravity = Gravity.START | Gravity.LEFT;
        root.addView(listPanel, plp);

        // Üstte kanal adı bilgisi
        infoText = new TextView(this);
        infoText.setTextColor(Color.WHITE);
        infoText.setTextSize(24);
        infoText.setTypeface(Typeface.DEFAULT_BOLD);
        infoText.setBackgroundColor(0xAA000000);
        infoText.setPadding(dp(18), dp(10), dp(18), dp(10));
        infoText.setVisibility(View.GONE);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.gravity = Gravity.TOP | Gravity.RIGHT;
        ilp.setMargins(0, dp(24), dp(24), 0);
        root.addView(infoText, ilp);

        // Rakamla kanal girişi göstergesi
        numberText = new TextView(this);
        numberText.setTextColor(0xFFFFD54F);
        numberText.setTextSize(48);
        numberText.setTypeface(Typeface.DEFAULT_BOLD);
        numberText.setBackgroundColor(0xAA000000);
        numberText.setPadding(dp(20), dp(6), dp(20), dp(6));
        numberText.setVisibility(View.GONE);
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.gravity = Gravity.TOP | Gravity.LEFT;
        nlp.setMargins(dp(24), dp(24), 0, 0);
        root.addView(numberText, nlp);

        setContentView(root);

        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_BUFFERING) {
                    spinner.setVisibility(View.VISIBLE);
                } else if (state == Player.STATE_READY) {
                    spinner.setVisibility(View.GONE);
                    retryCount = 0;
                } else if (state == Player.STATE_ENDED) {
                    // Canlı yayın koptuysa yeniden bağlan
                    onStreamProblem("Yayın kesildi");
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                onStreamProblem("Yayın açılamadı (" + error.getErrorCodeName() + ")");
            }
        });
    }

    // ------------------------------------------------------------ Kanal listesi

    private void loadChannels() {
        // 1) Daha önce dosyadan yüklenmiş liste varsa o, yoksa uygulamanın içine gömülü liste
        try {
            File saved = new File(getFilesDir(), SAVED_LIST);
            InputStream in = saved.exists() ? new FileInputStream(saved) : getAssets().open("kanallar.m3u");
            setChannels(PlaylistParser.parse(in));
        } catch (Exception e) {
            toast("Kanal listesi okunamadı");
        }
        startLastChannel();

        // 2) Ayarlardan bir liste adresi girildiyse internetten güncelle
        final String url = prefs().getString(KEY_URL, "");
        if (url.length() > 0) downloadPlaylist(url);
    }

    private void setChannels(List<Channel> list) {
        channels.clear();
        channels.addAll(list);
        adapter.notifyDataSetChanged();
    }

    private void startLastChannel() {
        if (channels.isEmpty()) {
            showList();
            toast("Listede kanal yok");
            return;
        }
        int last = prefs().getInt(KEY_LAST, 0);
        if (last < 0 || last >= channels.size()) last = 0;
        play(last);
    }

    private void downloadPlaylist(final String address) {
        spinner.setVisibility(View.VISIBLE);
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<Channel> result = null;
                String error = null;
                HttpURLConnection con = null;
                try {
                    con = (HttpURLConnection) new URL(address).openConnection();
                    con.setConnectTimeout(10000);
                    con.setReadTimeout(20000);
                    con.setInstanceFollowRedirects(true);
                    con.setRequestProperty("User-Agent", "KanalTV/1.0");
                    result = PlaylistParser.parse(con.getInputStream());
                } catch (Exception e) {
                    error = e.getClass().getSimpleName();
                } finally {
                    if (con != null) con.disconnect();
                }
                final List<Channel> fResult = result;
                final String fError = error;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        spinner.setVisibility(View.GONE);
                        if (fResult != null && !fResult.isEmpty()) {
                            boolean wasEmpty = current < 0;
                            setChannels(fResult);
                            toast(fResult.size() + " kanal yüklendi");
                            if (wasEmpty || current >= channels.size()) startLastChannel();
                        } else {
                            toast("Liste indirilemedi" + (fError != null ? " (" + fError + ")" : ""));
                        }
                    }
                });
            }
        }).start();
    }

    // ------------------------------------------------------------------ Oynatma

    private void play(int index) {
        if (channels.isEmpty()) return;
        if (index < 0) index = channels.size() - 1;
        if (index >= channels.size()) index = 0;
        handler.removeCallbacks(retryRunnable);
        current = index;
        retryCount = 0;
        prefs().edit().putInt(KEY_LAST, index).apply();
        adapter.notifyDataSetChanged();
        listView.setSelection(index + listView.getHeaderViewsCount());
        startStream();
        showInfo((index + 1) + ". " + channels.get(index).name);
    }

    private void startStream() {
        if (current < 0 || current >= channels.size()) return;
        spinner.setVisibility(View.VISIBLE);
        String url = channels.get(current).url;
        MediaItem.Builder item = new MediaItem.Builder().setUri(Uri.parse(url));
        if (url.toLowerCase().contains(".m3u8")) item.setMimeType(MimeTypes.APPLICATION_M3U8);
        player.setMediaItem(item.build());
        player.prepare();
        player.setPlayWhenReady(true);
    }

    private final Runnable retryRunnable = new Runnable() {
        @Override
        public void run() {
            startStream();
        }
    };

    private void onStreamProblem(String msg) {
        retryCount++;
        if (retryCount <= 5) {
            showInfo(msg + " – yeniden deneniyor (" + retryCount + ")");
            handler.removeCallbacks(retryRunnable);
            handler.postDelayed(retryRunnable, 3000);
        } else {
            spinner.setVisibility(View.GONE);
            showInfo(msg + ". Başka kanal seçin.");
        }
    }

    // -------------------------------------------------------------- Göstergeler

    private final Runnable hideInfo = new Runnable() {
        @Override
        public void run() {
            infoText.setVisibility(View.GONE);
        }
    };

    private void showInfo(String text) {
        infoText.setText(text);
        infoText.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideInfo);
        handler.postDelayed(hideInfo, 4000);
    }

    private void showList() {
        listPanel.setVisibility(View.VISIBLE);
        listView.requestFocus();
        listView.setSelection(Math.max(current, 0) + (current >= 0 ? listView.getHeaderViewsCount() : 0));
    }

    private void hideList() {
        listPanel.setVisibility(View.GONE);
        playerView.requestFocus();
    }

    private boolean listVisible() {
        return listPanel.getVisibility() == View.VISIBLE;
    }

    private final Runnable applyNumber = new Runnable() {
        @Override
        public void run() {
            numberText.setVisibility(View.GONE);
            try {
                int n = Integer.parseInt(typedNumber);
                if (n >= 1 && n <= channels.size()) play(n - 1);
                else toast("Kanal " + n + " yok");
            } catch (NumberFormatException ignored) {
            }
            typedNumber = "";
        }
    };

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ Ayarlar

    private void showSettings() {
        String[] items = {
                "USB bellekten / dosyadan yükle (.m3u, .m3u8)",
                "İnternet adresinden yükle (URL)",
                "Uygulamadaki varsayılan listeye dön"
        };
        new AlertDialog.Builder(this)
                .setTitle("Kanal listesi yükle")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) openFileBrowser();
                        else if (which == 1) showUrlDialog();
                        else {
                            new File(getFilesDir(), SAVED_LIST).delete();
                            prefs().edit().remove(KEY_URL).putInt(KEY_LAST, 0).apply();
                            current = -1;
                            loadChannels();
                        }
                    }
                })
                .setNegativeButton("İptal", null)
                .show();
    }

    // ----------------------------------------------------- Dosyadan liste yükleme

    private void openFileBrowser() {
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_STORAGE);
            return;
        }
        showDir(null);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_STORAGE) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) showDir(null);
            else toast("Dosyaları okuma izni verilmedi");
        }
    }

    /** dir == null ise USB ve hafıza konumlarını listeler. */
    private void showDir(final File dir) {
        final List<File> targets = new ArrayList<File>();
        final List<String> labels = new ArrayList<String>();

        if (dir == null) {
            String[] roots = {
                    Environment.getExternalStorageDirectory().getAbsolutePath(),
                    "/storage", "/mnt", "/mnt/usb_storage", "/mnt/media_rw", "/mnt/sda1", "/mnt/usb"
            };
            for (String r : roots) {
                File f = new File(r);
                if (f.isDirectory() && !containsPath(targets, f)) {
                    targets.add(f);
                    labels.add(r);
                }
            }
        } else {
            File parent = dir.getParentFile();
            targets.add(parent != null && parent.canRead() ? parent : null);
            labels.add(".. (üst klasör)");

            File[] files = dir.listFiles();
            if (files == null) {
                toast("Bu klasör okunamadı");
                files = new File[0];
            }
            Arrays.sort(files, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                    return a.getName().compareToIgnoreCase(b.getName());
                }
            });
            for (File f : files) {
                if (f.getName().startsWith(".")) continue;
                if (f.isDirectory()) {
                    targets.add(f);
                    labels.add("[" + f.getName() + "]");
                } else if (isPlaylistFile(f.getName())) {
                    targets.add(f);
                    labels.add(f.getName());
                }
            }
        }

        if (targets.isEmpty()) {
            toast("USB bellek veya hafıza bulunamadı");
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle(dir == null ? "Konum seçin" : dir.getAbsolutePath())
                .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        File t = targets.get(which);
                        if (t == null || t.isDirectory()) showDir(t);
                        else loadFile(t);
                    }
                })
                .setNegativeButton("İptal", null)
                .show();
    }

    private static boolean containsPath(List<File> list, File f) {
        for (File x : list) if (x.getAbsolutePath().equals(f.getAbsolutePath())) return true;
        return false;
    }

    private static boolean isPlaylistFile(String name) {
        String n = name.toLowerCase();
        return n.endsWith(".m3u") || n.endsWith(".m3u8") || n.endsWith(".txt");
    }

    private void loadFile(final File file) {
        spinner.setVisibility(View.VISIBLE);
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<Channel> result = null;
                try {
                    // Dosyayı oku, kanalları çıkar ve bir kopyasını uygulamaya kaydet
                    FileInputStream in = new FileInputStream(file);
                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    byte[] b = new byte[8192];
                    int n;
                    while ((n = in.read(b)) > 0) buf.write(b, 0, n);
                    in.close();
                    byte[] data = buf.toByteArray();
                    result = PlaylistParser.parse(new ByteArrayInputStream(data));
                    if (!result.isEmpty()) {
                        FileOutputStream out = new FileOutputStream(new File(getFilesDir(), SAVED_LIST));
                        out.write(data);
                        out.close();
                    }
                } catch (Exception e) {
                    result = null;
                }
                final List<Channel> fResult = result;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        spinner.setVisibility(View.GONE);
                        if (fResult == null) {
                            toast("Dosya okunamadı");
                        } else if (fResult.isEmpty()) {
                            toast("Dosyada kanal bulunamadı");
                        } else {
                            prefs().edit().remove(KEY_URL).putInt(KEY_LAST, 0).apply();
                            setChannels(fResult);
                            toast(fResult.size() + " kanal yüklendi");
                            play(0);
                            showList();
                        }
                    }
                });
            }
        }).start();
    }

    private void showUrlDialog() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("http://.../liste.m3u");
        input.setText(prefs().getString(KEY_URL, ""));
        new AlertDialog.Builder(this)
                .setTitle("M3U liste adresi (boş = gömülü liste)")
                .setView(input)
                .setPositiveButton("Kaydet ve yükle", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String u = input.getText().toString().trim();
                        prefs().edit().putString(KEY_URL, u).apply();
                        if (u.length() > 0) downloadPlaylist(u);
                        else loadChannels();
                    }
                })
                .setNegativeButton("İptal", null)
                .show();
    }

    // ------------------------------------------------------------ Kumanda tuşları

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // Rakamla kanal seçimi
        if (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
            typedNumber += (keyCode - KeyEvent.KEYCODE_0);
            if (typedNumber.length() > 4) typedNumber = typedNumber.substring(typedNumber.length() - 4);
            numberText.setText(typedNumber);
            numberText.setVisibility(View.VISIBLE);
            handler.removeCallbacks(applyNumber);
            handler.postDelayed(applyNumber, 1500);
            return true;
        }

        switch (keyCode) {
            case KeyEvent.KEYCODE_CHANNEL_UP:
            case KeyEvent.KEYCODE_PAGE_UP:
                play(current - 1);
                return true;
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
            case KeyEvent.KEYCODE_PAGE_DOWN:
                play(current + 1);
                return true;
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_SETTINGS:
                showSettings();
                return true;
        }

        if (!listVisible()) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    play(current - 1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    play(current + 1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    showList();
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                case KeyEvent.KEYCODE_INFO:
                    if (current >= 0) showInfo((current + 1) + ". " + channels.get(current).name);
                    return true;
            }
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            hideList();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        if (!listVisible()) {
            showList();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBackPress < 2000) {
            finish();
        } else {
            lastBackPress = now;
            toast("Çıkmak için tekrar Geri'ye basın (Sağ ok: listeyi kapat)");
        }
    }

    // --------------------------------------------------------------- Yaşam döngüsü

    @Override
    protected void onResume() {
        super.onResume();
        if (current >= 0 && player.getPlaybackState() == Player.STATE_IDLE) startStream();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(retryRunnable);
        player.stop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        player.release();
    }
}
