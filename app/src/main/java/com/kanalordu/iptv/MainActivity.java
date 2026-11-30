package com.kanalordu.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.media.MediaPlayer;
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
import android.widget.VideoView;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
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

    private final Handler handler = new Handler();
    private final List<Channel> channels = new ArrayList<Channel>();

    private VideoView video;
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

        video = new VideoView(this);
        FrameLayout.LayoutParams vlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        vlp.gravity = Gravity.CENTER;
        root.addView(video, vlp);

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
                play(pos);
                hideList();
            }
        });
        listPanel.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView hint = new TextView(this);
        hint.setText("OK: oynat   Menü: ayarlar   Geri x2: çıkış");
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

        video.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                spinner.setVisibility(View.GONE);
                retryCount = 0;
                video.start();
            }
        });
        video.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(MediaPlayer mp, int what, int extra) {
                onStreamProblem("Yayın açılamadı");
                return true; // sistemin hata penceresini gösterme
            }
        });
        video.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override
            public void onCompletion(MediaPlayer mp) {
                // Canlı yayın koptuysa yeniden bağlan
                onStreamProblem("Yayın kesildi");
            }
        });
        if (android.os.Build.VERSION.SDK_INT >= 17) {
            video.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                @Override
                public boolean onInfo(MediaPlayer mp, int what, int extra) {
                    if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) {
                        spinner.setVisibility(View.VISIBLE);
                    } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END
                            || what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                        spinner.setVisibility(View.GONE);
                    }
                    return false;
                }
            });
        }
    }

    // ------------------------------------------------------------ Kanal listesi

    private void loadChannels() {
        // 1) Uygulamanın içine gömülü liste
        try {
            InputStream in = getAssets().open("kanallar.m3u");
            setChannels(PlaylistParser.parse(in));
        } catch (Exception e) {
            toast("Gömülü liste okunamadı");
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
        listView.setSelection(index);
        startStream();
        showInfo((index + 1) + ". " + channels.get(index).name);
    }

    private void startStream() {
        if (current < 0 || current >= channels.size()) return;
        spinner.setVisibility(View.VISIBLE);
        video.stopPlayback();
        video.setVideoURI(Uri.parse(channels.get(current).url));
        video.requestFocus();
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
        if (current >= 0) listView.setSelection(current);
    }

    private void hideList() {
        listPanel.setVisibility(View.GONE);
        video.requestFocus();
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
        if (current >= 0 && !video.isPlaying()) startStream();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(retryRunnable);
        video.stopPlayback();
    }
}
