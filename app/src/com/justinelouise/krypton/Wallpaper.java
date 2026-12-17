package com.justinelouise.krypton;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.media.ExifInterface;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Toast;
import java.io.*;

/** The photo or looping video behind every screen, with adjustable blur. */
final class Wallpaper extends FrameLayout {
    private final SharedPreferences ui;
    private View media;
    private Bitmap photo;
    private MediaPlayer player;
    private boolean resumed, prepared;

    Wallpaper(Context c) {
        super(c);
        ui = c.getSharedPreferences("ui", 0);
        reload();
    }

    private File file() { return new File(getContext().getFilesDir(), "wallpaper"); }

    /** "image", "video" or "" for none. */
    String type() { return file().isFile() ? ui.getString("wall_type", "") : ""; }

    boolean active() { return !type().isEmpty(); }

    int blur() { return ui.getInt("wall_blur", 0); }

    boolean sound() { return ui.getBoolean("wall_sound", false); }

    void setBlur(int percent) {
        ui.edit().putInt("wall_blur", percent).apply();
        applyBlur();
    }

    void setSound(boolean on) {
        ui.edit().putBoolean("wall_sound", on).apply();
        if (player != null) player.setVolume(on ? 1 : 0, on ? 1 : 0);
    }

    void remove() {
        release();
        file().delete();
        ui.edit().remove("wall_type").apply();
        reload();
    }

    /** Copies the picked file into the app, so it stays after the original moves. Runs off the main thread. */
    void set(final Uri uri, final String type, final Runnable done) {
        new Thread(new Runnable() {
            @Override public void run() {
                final File part = new File(getContext().getFilesDir(), "wallpaper.part");
                boolean copied = false;
                try (InputStream in = getContext().getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(part)) {
                    byte[] b = new byte[65536];
                    for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
                    copied = true;
                } catch (Exception ignored) {
                }
                final boolean ok = copied;
                post(new Runnable() {
                    @Override public void run() {
                        if (ok && part.renameTo(file())) {
                            ui.edit().putString("wall_type", type).apply();
                            reload();
                            done.run();
                        } else {
                            part.delete();
                            toast("Could not use that file");
                        }
                    }
                });
            }
        }, "krypton-wallpaper").start();
    }

    void resume() {
        resumed = true;
        if (player != null && prepared) player.start();
    }

    void pause() {
        resumed = false;
        if (player != null && prepared) player.pause();
    }

    private void reload() {
        release();
        removeAllViews();
        media = null;
        photo = null;
        String type = type();
        setVisibility(type.isEmpty() ? GONE : VISIBLE);
        if (type.isEmpty()) return;
        if (type.equals("video")) {
            media = video();
        } else {
            ImageView i = new ImageView(getContext());
            i.setScaleType(ImageView.ScaleType.CENTER_CROP);
            photo = decode();
            i.setImageBitmap(photo);
            media = i;
        }
        addView(media, new LayoutParams(-1, -1));
        View scrim = new View(getContext());   // keeps text readable on bright pictures
        scrim.setBackgroundColor(0x66000000);
        addView(scrim, new LayoutParams(-1, -1));
        applyBlur();
    }

    /** The photo at about screen size, upright according to its EXIF tag. */
    private Bitmap decode() {
        String path = file().getPath();
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        int max = getResources().getDisplayMetrics().heightPixels;
        o.inSampleSize = 1;
        while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > max * 3 / 2) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        Bitmap b = BitmapFactory.decodeFile(path, o);
        if (b == null) return null;
        try {
            int turn = new ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
            int degrees = turn == 3 ? 180 : turn == 6 ? 90 : turn == 8 ? 270 : 0;
            if (degrees != 0) {
                Matrix m = new Matrix();
                m.postRotate(degrees);
                b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            }
        } catch (IOException ignored) {
        }
        return b;
    }

    /** Android 12+ blurs the photo or video itself. Older versions can only soften a photo. */
    private void applyBlur() {
        if (media == null) return;
        int percent = blur();
        if (Build.VERSION.SDK_INT >= 31) {
            try {   // by reflection so that an older android.jar still compiles
                Class<?> effect = Class.forName("android.graphics.RenderEffect");
                float radius = percent * 0.5f * getResources().getDisplayMetrics().density;
                Object blur = percent == 0 ? null : effect
                        .getMethod("createBlurEffect", float.class, float.class, Shader.TileMode.class)
                        .invoke(null, radius, radius, Shader.TileMode.CLAMP);
                View.class.getMethod("setRenderEffect", effect).invoke(media, blur);
            } catch (Exception ignored) {
            }
        } else if (media instanceof ImageView && photo != null) {
            float k = 1 + percent / 4f;
            ((ImageView) media).setImageBitmap(percent == 0 ? photo : Bitmap.createScaledBitmap(photo,
                    Math.max(1, (int) (photo.getWidth() / k)), Math.max(1, (int) (photo.getHeight() / k)), true));
        }
    }

    private View video() {
        final TextureView view = new TextureView(getContext());
        view.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { play(view, new Surface(s)); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { crop(view); }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture s) { }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
                release();
                return true;
            }
        });
        return view;
    }

    private void play(final TextureView view, Surface surface) {
        release();
        player = new MediaPlayer();
        try {
            player.setDataSource(file().getPath());
            player.setSurface(surface);
            player.setLooping(true);
            player.setVolume(sound() ? 1 : 0, sound() ? 1 : 0);
            player.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
                @Override public void onVideoSizeChanged(MediaPlayer p, int w, int h) { crop(view); }
            });
            player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override public void onPrepared(MediaPlayer p) {
                    prepared = true;
                    if (resumed) p.start();
                }
            });
            player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer p, int what, int extra) {
                    toast("This video cannot be played");
                    return true;
                }
            });
            player.prepareAsync();
        } catch (Exception e) {
            toast("This video cannot be played");
        }
    }

    /** Fills the screen without stretching, like CENTER_CROP. */
    private void crop(TextureView view) {
        if (player == null) return;
        float vw = view.getWidth(), vh = view.getHeight(), w = player.getVideoWidth(), h = player.getVideoHeight();
        if (vw == 0 || vh == 0 || w == 0 || h == 0) return;
        float scale = Math.max(vw / w, vh / h);
        Matrix m = new Matrix();
        m.setScale(w * scale / vw, h * scale / vh, vw / 2, vh / 2);
        view.setTransform(m);
    }

    private void release() {
        if (player != null) player.release();
        player = null;
        prepared = false;
    }

    private void toast(String s) {
        Toast.makeText(getContext(), s, Toast.LENGTH_LONG).show();
    }
}
