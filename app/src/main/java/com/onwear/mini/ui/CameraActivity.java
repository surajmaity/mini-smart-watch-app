package com.onwear.mini.ui;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Log;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.onwear.mini.App;
import com.onwear.mini.R;
import com.onwear.mini.ble.Watch;

import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;

/** Viewfinder with the watch as remote shutter. Photos go to Pictures/Mini OnWear. */
public class CameraActivity extends Activity implements TextureView.SurfaceTextureListener {

    private static final String TAG = "Camera";
    private static CameraActivity visible;

    private App app;
    private TextureView view;
    private TextView hint;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader reader;
    private Surface surface;
    private Size previewSize;
    private int sensorOrientation;
    private boolean front;
    private boolean running;

    /** From the watch's shutter button. Main thread. */
    public static void takePicture() {
        if (visible != null) {
            visible.shoot();
        }
    }

    public static void closeFromWatch() {
        if (visible != null) {
            visible.finish();
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        app = App.get(this);
        FrameLayout root = new FrameLayout(this);
        root.setFitsSystemWindows(true);
        view = new TextureView(this);
        view.setSurfaceTextureListener(this);
        root.addView(view, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        root.addView(Ui.icon(this, R.drawable.ic_back, "Back", v -> finish()),
                new FrameLayout.LayoutParams(Ui.dp(this, 56), Ui.dp(this, 56), Gravity.TOP | Gravity.START));
        root.addView(Ui.icon(this, R.drawable.ic_sync, "Switch camera", v -> {
            front = !front;
            close();
            open();
        }), new FrameLayout.LayoutParams(Ui.dp(this, 56), Ui.dp(this, 56), Gravity.TOP | Gravity.END));
        hint = Ui.text(this, "", 14, R.color.text);
        hint.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams h = new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.BOTTOM);
        h.bottomMargin = Ui.dp(this, 128);
        root.addView(hint, h);
        View shutter = new View(this);
        android.graphics.drawable.GradientDrawable edge = new android.graphics.drawable.GradientDrawable();
        edge.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        edge.setStroke(Ui.dp(this, 3), getColor(R.color.text));
        shutter.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{edge,
                new android.graphics.drawable.InsetDrawable(Ui.rounded(this, R.color.coral, 36, true), Ui.dp(this, 7))}));
        shutter.setContentDescription("Take photo");
        shutter.setOnClickListener(v -> shoot());
        FrameLayout.LayoutParams s = new FrameLayout.LayoutParams(Ui.dp(this, 72), Ui.dp(this, 72),
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        s.bottomMargin = Ui.dp(this, 36);
        root.addView(shutter, s);
        setContentView(root);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            open();
        } else {
            Toast.makeText(this, "The camera permission is needed to take photos", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = this;
        running = true;
        remote(true);
        open();
    }

    @Override
    protected void onPause() {
        visible = null;
        running = false;
        remote(false);
        close();
        super.onPause();
    }

    /** Opens or closes the shutter screen on the watch. */
    private void remote(boolean on) {
        boolean ready = app.client().isReady();
        hint.setText(ready ? "Use the button on your watch" : "Connect your watch to use it as a remote");
        if (ready) {
            App.IO.execute(() -> {
                try {
                    Watch.camera(app.client(), on);
                } catch (Exception e) {
                    Log.w(TAG, "remote shutter", e);
                }
            });
        }
    }

    // ---------------------------------------------------------------- camera

    private void open() {
        if (!running || camera != null || !view.isAvailable()
                || checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        CameraManager manager = getSystemService(CameraManager.class);
        try {
            String id = null;
            int wanted = front ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK;
            for (String c : manager.getCameraIdList()) {
                Integer facing = manager.getCameraCharacteristics(c).get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == wanted) {
                    id = c;
                    break;
                }
            }
            if (id == null) {
                throw new IllegalStateException("no such camera");
            }
            CameraCharacteristics info = manager.getCameraCharacteristics(id);
            Integer orientation = info.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOrientation = orientation == null ? 90 : orientation;
            StreamConfigurationMap map = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size photo = largest(map.getOutputSizes(ImageFormat.JPEG), null, Integer.MAX_VALUE);
            previewSize = largest(map.getOutputSizes(SurfaceTexture.class), photo, 1920);
            reader = ImageReader.newInstance(photo.getWidth(), photo.getHeight(), ImageFormat.JPEG, 2);
            reader.setOnImageAvailableListener(r -> save(r.acquireNextImage()),
                    new android.os.Handler(getMainLooper()));
            manager.openCamera(id, getMainExecutor(), new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice device) {
                    if (!running) {
                        device.close();
                        return;
                    }
                    camera = device;
                    preview();
                }

                @Override
                public void onDisconnected(CameraDevice device) {
                    device.close();
                    camera = null;
                }

                @Override
                public void onError(CameraDevice device, int error) {
                    device.close();
                    camera = null;
                    failed(new IllegalStateException("camera error " + error));
                }
            });
        } catch (CameraAccessException | RuntimeException e) {
            failed(e);
        }
    }

    /** The largest size, optionally with the shape of another one. */
    private static Size largest(Size[] sizes, Size shape, int maxWidth) {
        Size best = null;
        for (Size s : sizes) {
            boolean fits = s.getWidth() <= maxWidth && (shape == null
                    || Math.abs(s.getWidth() / (float) s.getHeight() - shape.getWidth() / (float) shape.getHeight()) < 0.02f);
            if (fits && (best == null || s.getWidth() * (long) s.getHeight() > best.getWidth() * (long) best.getHeight())) {
                best = s;
            }
        }
        return best != null ? best : sizes[0];
    }

    private void preview() {
        SurfaceTexture texture = view.getSurfaceTexture();
        if (texture == null) {
            return;
        }
        texture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
        fit();
        surface = new Surface(texture);
        try {
            CaptureRequest.Builder request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            request.addTarget(surface);
            request.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            camera.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                    Arrays.asList(new OutputConfiguration(surface), new OutputConfiguration(reader.getSurface())),
                    getMainExecutor(), new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(CameraCaptureSession s) {
                            if (camera == null) {
                                return;
                            }
                            session = s;
                            try {
                                s.setRepeatingRequest(request.build(), null, null);
                            } catch (CameraAccessException | IllegalStateException e) {
                                failed(e);
                            }
                        }

                        @Override
                        public void onConfigureFailed(CameraCaptureSession s) {
                            failed(new IllegalStateException("camera configuration failed"));
                        }
                    }));
        } catch (CameraAccessException | IllegalStateException e) {
            failed(e);
        }
    }

    /** Fills the screen without stretching; the sensor image is landscape, the activity portrait. */
    private void fit() {
        float w = view.getWidth();
        float h = view.getHeight();
        float imageW = previewSize.getHeight();
        float imageH = previewSize.getWidth();
        float scale = Math.max(w / imageW, h / imageH);
        Matrix m = new Matrix();
        m.setScale(imageW * scale / w, imageH * scale / h, w / 2, h / 2);
        view.setTransform(m);
    }

    private void shoot() {
        if (session == null || camera == null) {
            return;
        }
        try {
            CaptureRequest.Builder request = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            request.addTarget(reader.getSurface());
            request.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            request.set(CaptureRequest.JPEG_ORIENTATION, sensorOrientation); // the activity is locked to portrait
            session.capture(request.build(), null, null);
            view.setAlpha(0.2f);
            view.animate().alpha(1).setDuration(250);
        } catch (CameraAccessException | IllegalStateException e) {
            failed(e);
        }
    }

    private void save(Image image) {
        if (image == null) {
            return;
        }
        ByteBuffer buffer = image.getPlanes()[0].getBuffer();
        byte[] jpeg = new byte[buffer.remaining()];
        buffer.get(jpeg);
        image.close();
        App.NET.execute(() -> {
            String message = "Photo saved";
            ContentValues v = new ContentValues();
            v.put(MediaStore.Images.Media.DISPLAY_NAME, "watch_" + System.currentTimeMillis() + ".jpg");
            v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Mini OnWear");
            Uri uri = null;
            try {
                uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    out.write(jpeg);
                }
            } catch (Exception e) {
                Log.w(TAG, "saving failed", e);
                if (uri != null) {
                    getContentResolver().delete(uri, null, null);
                }
                message = "Couldn't save the photo";
            }
            String m = message;
            runOnUiThread(() -> Toast.makeText(app, m, Toast.LENGTH_SHORT).show());
        });
    }

    private void failed(Exception e) {
        Log.w(TAG, "camera", e);
        hint.setText("The camera is not available right now");
    }

    private void close() {
        if (session != null) {
            session.close();
            session = null;
        }
        if (camera != null) {
            camera.close();
            camera = null;
        }
        if (reader != null) {
            reader.close();
            reader = null;
        }
        if (surface != null) {
            surface.release();
            surface = null;
        }
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
        open();
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
        if (previewSize != null) {
            fit();
        }
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture texture) {
    }
}
