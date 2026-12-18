package com.cozyting.miplay.hook.merge;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MergedAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private static final String TAG = "MiPlayHook";
    private static final int TYPE_DEVICE = 0x7FFF5A5A;
    private static final int TYPE_TRANSPORT = 0x7FFF5A5C;
    private static final int ICON_PHONE = 0;
    private static final int ICON_SPEAKER = 1;
    private static final int ICON_TV = 2;
    private static final int ICON_PREV = 3;
    private static final int ICON_PLAY = 4;
    private static final int ICON_PAUSE = 5;
    private static final int ICON_NEXT = 6;
    private static final Uri HUB = Uri.parse("content://com.cozyting.miplay.hook.hub");

    private final RecyclerView.Adapter base;
    private final Context context;
    private final RecyclerView.AdapterDataObserver observer;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread workerThread;
    private final Handler worker;
    private final List<Dev> devices = new ArrayList<Dev>();
    private final Set<String> selectedIds = new HashSet<String>();
    private volatile MediaController controller;
    private volatile int lastPlayState = -100;
    private int volume = 50;
    private volatile boolean casting = false;
    private long lastVolumeAt = 0;
    private volatile boolean pollActive = false;
    private boolean receiverRegistered = false;

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            if (!pollActive) return;
            worker.post(new Runnable() { @Override public void run() { if (pollActive) pollOnce(); } });
        }
    };

    @SuppressWarnings("rawtypes")
    public MergedAdapter(RecyclerView.Adapter base, Context context, MediaController controller) {
        this.base = base;
        this.context = context;
        this.controller = controller;
        this.selectedIds.add("this");
        this.lastPlayState = playbackState();
        this.observer = new RecyclerView.AdapterDataObserver() {
            @Override public void onChanged() { notifyDataSetChanged(); }
            @Override public void onItemRangeChanged(int p, int c) { notifyItemRangeChanged(p + 1, c); }
            @Override public void onItemRangeChanged(int p, int c, Object payload) { notifyItemRangeChanged(p + 1, c, payload); }
            @Override public void onItemRangeInserted(int p, int c) { notifyItemRangeInserted(p + 1, c); }
            @Override public void onItemRangeRemoved(int p, int c) { notifyItemRangeRemoved(p + 1, c); }
            @Override public void onItemRangeMoved(int from, int to, int c) { notifyItemMoved(from + 1, to + 1); }
        };
        base.registerAdapterDataObserver(observer);
        workerThread = new HandlerThread("miplay-panel");
        workerThread.start();
        worker = new Handler(workerThread.getLooper());
    }

    public void setController(MediaController mc) {
        if (mc == null || mc == controller) return;
        boolean wasNull = controller == null;
        controller = mc;
        int st = playbackState();
        if (wasNull || st != lastPlayState) {
            lastPlayState = st;
            main.post(new Runnable() { @Override public void run() { notifyDataSetChanged(); } });
        }
    }

    private static final class Dev {
        final String id;
        final String name;
        final int kind;
        Dev(String id, String name, int kind) { this.id = id; this.name = name; this.kind = kind; }
    }

    @Override public void onAttachedToRecyclerView(RecyclerView rv) {
        super.onAttachedToRecyclerView(rv);
        pollActive = true;
        try {
            IntentFilter f = new IntentFilter("com.cozyting.miplay.STATE_CHANGED");
            boolean ok = false;
            try {
                java.lang.reflect.Method m = Context.class.getMethod("registerReceiver",
                        BroadcastReceiver.class, IntentFilter.class, int.class);
                m.invoke(context, stateReceiver, f, Integer.valueOf(2));
                ok = true;
            } catch (Throwable ignored) {}
            if (!ok) context.registerReceiver(stateReceiver, f);
            receiverRegistered = true;
        } catch (Throwable t) { Log.w(TAG, "register receiver failed", t); }
        worker.post(new Runnable() {
            @Override public void run() {
                try {
                    Bundle b = new Bundle();
                    b.putBoolean("visible", true);
                    context.getContentResolver().call(HUB, "panelVisible", null, b);
                } catch (Throwable ignored) {}
            }
        });
        schedule(0);
    }

    @Override public void onDetachedFromRecyclerView(RecyclerView rv) {
        pollActive = false;
        worker.removeCallbacksAndMessages(null);
        if (receiverRegistered) {
            try { context.unregisterReceiver(stateReceiver); } catch (Throwable ignored) {}
            receiverRegistered = false;
        }
        try {
            Bundle b = new Bundle();
            b.putBoolean("visible", false);
            context.getContentResolver().call(HUB, "panelVisible", null, b);
        } catch (Throwable ignored) {}
        super.onDetachedFromRecyclerView(rv);
    }

    private int playbackState() {
        try {
            MediaController mc = controller;
            if (mc == null) return -100;
            PlaybackState ps = mc.getPlaybackState();
            return ps == null ? -100 : ps.getState();
        } catch (Throwable t) {
            return -100;
        }
    }

    private void pollOnce() {
        if (!pollActive) return;
        try {
            Bundle b = context.getContentResolver().call(HUB, "devices", null, null);
            String json = b == null ? null : b.getString("json");
            if (json != null) applyJson(json);
        } catch (Throwable t) {
            Log.w(TAG, "hub call failed: " + t);
        }
        int st = playbackState();
        if (st != lastPlayState) {
            lastPlayState = st;
            reportPlayback(st);
            main.post(new Runnable() { @Override public void run() { notifyDataSetChanged(); } });
        }
    }

    private void reportPlayback(final int state) {
        worker.post(new Runnable() {
            @Override public void run() {
                try {
                    Bundle b = new Bundle();
                    b.putInt("state", state);
                    context.getContentResolver().call(HUB, "playback", null, b);
                } catch (Throwable ignored) {}
            }
        });
    }

    private void schedule(long delay) {
        if (!pollActive) return;
        worker.postDelayed(new Runnable() {
            @Override public void run() {
                pollOnce();
                schedule(6000);
            }
        }, delay);
    }

    private void applyJson(String json) {
        try {
            JSONObject o = new JSONObject(json);
            JSONArray arr = o.optJSONArray("devices");
            final List<Dev> nd = new ArrayList<Dev>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject d = arr.optJSONObject(i);
                    if (d == null) continue;
                    if (!d.optBoolean("castable", true)) continue;
                    String id = d.optString("id", "").trim();
                    if (id.isEmpty()) continue;
                    String name = d.optString("name", id).trim();
                    if (name.isEmpty()) name = id;
                    String kind = d.optString("kind", "SPEAKER");
                    int k = "TV".equalsIgnoreCase(kind) ? ICON_TV
                            : ("THIS_DEVICE".equalsIgnoreCase(kind) ? ICON_PHONE : ICON_SPEAKER);
                    boolean dup = false;
                    for (Dev x : nd) if (x.id.equals(id)) { dup = true; break; }
                    if (!dup) nd.add(new Dev(id, name, k));
                }
            }
            final boolean cNow = o.optBoolean("casting", false);
            final Set<String> sel = new HashSet<String>();
            if (cNow) {
                JSONArray act = o.optJSONArray("activeIps");
                if (act != null) {
                    for (int i = 0; i < act.length(); i++) {
                        String s = act.optString(i, "").trim();
                        if (!s.isEmpty()) sel.add(s);
                    }
                } else {
                    String active = o.optString("active", "").trim();
                    if (!active.isEmpty()) sel.add(active);
                }
            }
            if (sel.isEmpty()) sel.add("this");
            final int vol = o.optInt("volume", volume);
            main.post(new Runnable() {
                @Override public void run() {
                    boolean changed = !same(devices, nd) || !selectedIds.equals(sel)
                            || volume != vol || casting != cNow;
                    if (changed) {
                        devices.clear();
                        devices.addAll(nd);
                        selectedIds.clear();
                        selectedIds.addAll(sel);
                        volume = vol;
                        casting = cNow;
                        notifyDataSetChanged();
                    }
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "parse devices", t);
        }
    }

    private static boolean same(List<Dev> a, List<Dev> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).id.equals(b.get(i).id) || !a.get(i).name.equals(b.get(i).name)
                    || a.get(i).kind != b.get(i).kind) return false;
        }
        return true;
    }

    @Override public int getItemCount() {
        return base.getItemCount() + 1 + devices.size() + (casting ? 1 : 0);
    }

    @Override public int getItemViewType(int position) {
        int bc = base.getItemCount();
        if (position == 0) return TYPE_TRANSPORT;
        if (position <= bc) return base.getItemViewType(position - 1);
        return TYPE_DEVICE;
    }

    @SuppressWarnings("unchecked")
    @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
        if (viewType == TYPE_TRANSPORT) return new TransportHolder(newTransportRow(parent.getContext()));
        if (viewType == TYPE_DEVICE) return new DeviceHolder(newRow(parent.getContext()));
        return base.onCreateViewHolder(parent, viewType);
    }

    @SuppressWarnings("unchecked")
    @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
        int bc = base.getItemCount();
        if (position == 0) { ((TransportHolder) holder).bind(); return; }
        if (position <= bc) {
            base.onBindViewHolder(holder, position - 1);
            attachNativeTapStop(holder.itemView);
            return;
        }
        int e = position - bc - 1;
        if (e < devices.size()) {
            Dev d = devices.get(e);
            ((DeviceHolder) holder).bind(d.name, d.id, d.kind, selectedIds.contains(d.id));
        } else {
            ((DeviceHolder) holder).bind("切回本机", "this", ICON_PHONE, selectedIds.contains("this"));
        }
    }

    @Override public void onViewRecycled(RecyclerView.ViewHolder holder) {
        if (!(holder instanceof DeviceHolder) && !(holder instanceof TransportHolder)) base.onViewRecycled(holder);
    }

    @Override public void onViewAttachedToWindow(RecyclerView.ViewHolder holder) {
        if (!(holder instanceof DeviceHolder) && !(holder instanceof TransportHolder)) base.onViewAttachedToWindow(holder);
    }

    @Override public void onViewDetachedFromWindow(RecyclerView.ViewHolder holder) {
        if (!(holder instanceof DeviceHolder) && !(holder instanceof TransportHolder)) base.onViewDetachedFromWindow(holder);
    }

    private void select(final String id) {
        selectedIds.clear();
        selectedIds.add(id);
        notifyDataSetChanged();
        worker.post(new Runnable() {
            @Override public void run() {
                try {
                    Bundle b = new Bundle();
                    b.putString("id", id);
                    MediaController mc = controller;
                    b.putString("pkg", mc == null ? "" : mc.getPackageName());
                    context.getContentResolver().call(HUB, "select", null, b);
                } catch (Throwable t) { Log.w(TAG, "select call failed", t); }
            }
        });
    }

    private void toggleGroup(final String id) {
        if ("this".equals(id)) return;
        if (selectedIds.contains(id)) {
            selectedIds.remove(id);
            if (selectedIds.isEmpty()) selectedIds.add("this");
        } else {
            selectedIds.remove("this");
            selectedIds.add(id);
        }
        notifyDataSetChanged();
        worker.post(new Runnable() {
            @Override public void run() {
                try {
                    Bundle b = new Bundle();
                    b.putString("id", id);
                    MediaController mc = controller;
                    b.putString("pkg", mc == null ? "" : mc.getPackageName());
                    context.getContentResolver().call(HUB, "toggleGroup", null, b);
                } catch (Throwable t) { Log.w(TAG, "toggleGroup call failed", t); }
            }
        });
    }

    private final class DeviceHolder extends RecyclerView.ViewHolder {
        final VolRow root;
        final ImageView iv;
        final TextView tv;
        final GradientDrawable bg;

        DeviceHolder(VolRow row) {
            super(row);
            root = row;
            iv = (ImageView) row.getChildAt(0);
            tv = (TextView) row.getChildAt(1);
            bg = (GradientDrawable) row.getBackground();
        }

        void bind(final String name, final String id, int kind, final boolean selected) {
            tv.setText(name);
            bg.setColor(selected ? 0xFFEDEDED : 0x30FFFFFF);
            tv.setTextColor(selected ? 0xFF111111 : 0xFFFFFFFF);
            iv.setImageBitmap(icon(context, kind, selected ? 0xFF2F6BFF : 0xFFFFFFFF));
            root.setFill(selected ? volume / 100f : 0f);
            root.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    select(id);
                    Toast.makeText(context, "切换到 " + name, Toast.LENGTH_SHORT).show();
                    Log.i(TAG, "select " + id);
                }
            });
            if (selected) {
                root.setOnTouchListener(new View.OnTouchListener() {
                    private int lastLevel = -1;
                    @Override public boolean onTouch(View v, MotionEvent ev) {
                        int w = v.getWidth();
                        if (w <= 0) return true;
                        float x = ev.getX();
                        int level = Math.round(Math.max(0f, Math.min(1f, x / w)) * 100f);
                        int action = ev.getActionMasked();
                        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                            if (level != lastLevel) {
                                lastLevel = level;
                                volume = level;
                                root.setFill(level / 100f);
                                requestVolume(level, false);
                            }
                        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                            requestVolume(level, true);
                        }
                        return true;
                    }
                });
            } else {
                root.setOnTouchListener(null);
                if ("this".equals(id)) {
                    root.setOnLongClickListener(null);
                } else {
                    root.setOnLongClickListener(new View.OnLongClickListener() {
                        @Override public boolean onLongClick(View v) {
                            toggleGroup(id);
                            Toast.makeText(context, "已切换多设备组合", Toast.LENGTH_SHORT).show();
                            return true;
                        }
                    });
                }
            }
        }
    }

    private final class TransportHolder extends RecyclerView.ViewHolder {
        final ImageView prev;
        final ImageView play;
        final ImageView next;

        TransportHolder(LinearLayout row) {
            super(row);
            prev = (ImageView) row.getChildAt(0);
            play = (ImageView) row.getChildAt(1);
            next = (ImageView) row.getChildAt(2);
        }

        void bind() {
            final MediaController mc = controller;
            boolean playing = playbackState() == PlaybackState.STATE_PLAYING;
            prev.setImageBitmap(transportIcon(context, ICON_PREV, 0xFFFFFFFF));
            next.setImageBitmap(transportIcon(context, ICON_NEXT, 0xFFFFFFFF));
            play.setImageBitmap(transportIcon(context, playing ? ICON_PAUSE : ICON_PLAY, 0xFFFFFFFF));
            prev.setAlpha(mc == null ? 0.35f : 1f);
            play.setAlpha(mc == null ? 0.35f : 1f);
            next.setAlpha(mc == null ? 0.35f : 1f);
            prev.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    MediaController c = controller;
                    if (c != null) { c.getTransportControls().skipToPrevious(); refreshSoon(); }
                }
            });
            play.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    MediaController c = controller;
                    if (c == null) return;
                    if (playbackState() == PlaybackState.STATE_PLAYING) c.getTransportControls().pause();
                    else c.getTransportControls().play();
                    refreshSoon();
                }
            });
            next.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    MediaController c = controller;
                    if (c != null) { c.getTransportControls().skipToNext(); refreshSoon(); }
                }
            });
        }
    }

    private void refreshSoon() {
        main.postDelayed(new Runnable() {
            @Override public void run() {
                int st = playbackState();
                if (st != lastPlayState) { lastPlayState = st; reportPlayback(st); notifyDataSetChanged(); }
            }
        }, 350);
    }

    private void attachNativeTapStop(final View v) {
        final View.OnTouchListener l = new View.OnTouchListener() {
            private float dx, dy;
            private long dt;

            @Override public boolean onTouch(View view, MotionEvent ev) {
                int a = ev.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    dx = ev.getRawX();
                    dy = ev.getRawY();
                    dt = android.os.SystemClock.uptimeMillis();
                } else if (a == MotionEvent.ACTION_UP) {
                    long dur = android.os.SystemClock.uptimeMillis() - dt;
                    double dist = Math.hypot(ev.getRawX() - dx, ev.getRawY() - dy);
                    if (casting && dur < 350 && dist < dp(context, 10)) {
                        stopCastFromPanel();
                    }
                }
                return false;
            }
        };
        attachTouchRec(v, l);
    }

    private void attachTouchRec(View v, View.OnTouchListener l) {
        v.setOnTouchListener(l);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                attachTouchRec(g.getChildAt(i), l);
            }
        }
    }

    private void stopCastFromPanel() {
        worker.post(new Runnable() {
            @Override public void run() {
                try {
                    context.getContentResolver().call(HUB, "stop", null, null);
                    Log.i(TAG, "native row tapped, stop cast");
                } catch (Throwable t) { Log.w(TAG, "stop from panel failed", t); }
            }
        });
    }

    private void requestVolume(final int level, boolean force) {
        long now = android.os.SystemClock.uptimeMillis();
        if (!force && now - lastVolumeAt < 60) return;
        lastVolumeAt = now;
        worker.post(new Runnable() {
            @Override public void run() {
                try {
                    Bundle b = new Bundle();
                    b.putInt("level", level);
                    context.getContentResolver().call(HUB, "volume", null, b);
                } catch (Throwable t) { Log.w(TAG, "volume call failed", t); }
            }
        });
    }

    private static final class VolRow extends LinearLayout {
        private float fill = 0f;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        VolRow(Context ctx) {
            super(ctx);
            fillPaint.setColor(0x332F6BFF);
        }

        void setFill(float f) {
            fill = Math.max(0f, Math.min(1f, f));
            invalidate();
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            if (fill > 0.001f) {
                canvas.drawRect(0f, 0f, getWidth() * fill, getHeight(), fillPaint);
            }
            super.dispatchDraw(canvas);
        }
    }

    private static VolRow newRow(Context ctx) {
        VolRow row = new VolRow(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(ctx, 16), 0, dp(ctx, 16), 0);
        RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT, dp(ctx, 52));
        lp.bottomMargin = dp(ctx, 8);
        row.setLayoutParams(lp);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(ctx, 26));
        row.setBackground(bg);
        row.setClipToOutline(true);
        ImageView iv = new ImageView(ctx);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(ctx, 24), dp(ctx, 24));
        ilp.rightMargin = dp(ctx, 14);
        iv.setLayoutParams(ilp);
        row.addView(iv);
        TextView tv = new TextView(ctx);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(tv);
        return row;
    }

    private static LinearLayout newTransportRow(Context ctx) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setPadding(dp(ctx, 12), 0, dp(ctx, 12), 0);
        RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT, dp(ctx, 54));
        lp.bottomMargin = dp(ctx, 8);
        row.setLayoutParams(lp);
        ImageView prev = new ImageView(ctx);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 40));
        plp.leftMargin = dp(ctx, 46);
        plp.rightMargin = dp(ctx, 26);
        prev.setLayoutParams(plp);
        prev.setScaleType(ImageView.ScaleType.CENTER);
        prev.setPadding(dp(ctx, 8), dp(ctx, 8), dp(ctx, 8), dp(ctx, 8));
        row.addView(prev);

        ImageView play = new ImageView(ctx);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48));
        clp.leftMargin = dp(ctx, 8);
        clp.rightMargin = dp(ctx, 8);
        play.setLayoutParams(clp);
        play.setBackground(null);
        play.setScaleType(ImageView.ScaleType.CENTER);
        play.setPadding(dp(ctx, 12), dp(ctx, 12), dp(ctx, 12), dp(ctx, 12));
        row.addView(play);

        ImageView next = new ImageView(ctx);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 40));
        nlp.leftMargin = dp(ctx, 26);
        nlp.rightMargin = dp(ctx, 46);
        next.setLayoutParams(nlp);
        next.setScaleType(ImageView.ScaleType.CENTER);
        next.setPadding(dp(ctx, 8), dp(ctx, 8), dp(ctx, 8), dp(ctx, 8));
        row.addView(next);
        return row;
    }

    private static Bitmap icon(Context ctx, int kind, int color) {
        int size = dp(ctx, 24);
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, size * 0.085f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        float s = size;
        if (kind == ICON_PHONE) {
            c.drawRoundRect(new RectF(s * 0.28f, s * 0.10f, s * 0.72f, s * 0.90f), s * 0.10f, s * 0.10f, p);
            Paint f = new Paint(p); f.setStyle(Paint.Style.FILL);
            c.drawCircle(s * 0.5f, s * 0.79f, s * 0.045f, f);
        } else if (kind == ICON_SPEAKER) {
            c.drawRoundRect(new RectF(s * 0.26f, s * 0.08f, s * 0.74f, s * 0.92f), s * 0.18f, s * 0.18f, p);
            c.drawCircle(s * 0.5f, s * 0.34f, s * 0.11f, p);
            Paint f = new Paint(p); f.setStyle(Paint.Style.FILL);
            c.drawCircle(s * 0.5f, s * 0.68f, s * 0.05f, f);
        } else {
            c.drawRoundRect(new RectF(s * 0.08f, s * 0.16f, s * 0.92f, s * 0.70f), s * 0.08f, s * 0.08f, p);
            c.drawLine(s * 0.34f, s * 0.86f, s * 0.5f, s * 0.70f, p);
            c.drawLine(s * 0.66f, s * 0.86f, s * 0.5f, s * 0.70f, p);
        }
        return bmp;
    }

    private static Bitmap transportIcon(Context ctx, int kind, int color) {
        int size = dp(ctx, 24);
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);
        float s = size;
        Path path = new Path();
        if (kind == ICON_PLAY) {
            path.moveTo(s * 0.32f, s * 0.18f);
            path.lineTo(s * 0.80f, s * 0.50f);
            path.lineTo(s * 0.32f, s * 0.82f);
            path.close();
            c.drawPath(path, p);
        } else if (kind == ICON_PAUSE) {
            c.drawRoundRect(new RectF(s * 0.28f, s * 0.18f, s * 0.42f, s * 0.82f), s * 0.05f, s * 0.05f, p);
            c.drawRoundRect(new RectF(s * 0.58f, s * 0.18f, s * 0.72f, s * 0.82f), s * 0.05f, s * 0.05f, p);
        } else if (kind == ICON_PREV) {
            c.drawRoundRect(new RectF(s * 0.20f, s * 0.18f, s * 0.30f, s * 0.82f), 2, 2, p);
            path.moveTo(s * 0.80f, s * 0.18f);
            path.lineTo(s * 0.80f, s * 0.82f);
            path.lineTo(s * 0.36f, s * 0.50f);
            path.close();
            c.drawPath(path, p);
        } else if (kind == ICON_NEXT) {
            c.drawRoundRect(new RectF(s * 0.70f, s * 0.18f, s * 0.80f, s * 0.82f), 2, 2, p);
            path.moveTo(s * 0.20f, s * 0.18f);
            path.lineTo(s * 0.20f, s * 0.82f);
            path.lineTo(s * 0.64f, s * 0.50f);
            path.close();
            c.drawPath(path, p);
        }
        return bmp;
    }

    private static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}
