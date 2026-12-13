package com.mockdrive.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import android.util.Size;

import androidx.camera.core.CameraSelector;
import androidx.camera.core.ConcurrentCamera;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.UseCaseGroup;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.FallbackStrategy;
import androidx.camera.video.FileOutputOptions;
import androidx.camera.video.Quality;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoRecordEvent;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LifecycleOwner;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.components.containers.Category;
import com.google.mediapipe.tasks.components.containers.Detection;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.core.Delegate;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker;
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult;
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector;
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetectorResult;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Cameras for MockDrive: the road (back camera) and the driver (front camera), recorded to MP4,
 * with on-phone AI. Driver frames -> head direction (for mirror / junction checks).
 * Road frames -> cars, cyclists, traffic lights (with their colour) and STOP signs.
 * Results are passed to the web app through Listener.
 */
public class CameraEngine {
    public interface Listener {
        void onPose(long t, float yaw, float pitch, boolean face);
        void onRoad(long t, String json);
        void onThumb(String which, String dataUrl);
        void onStatus(String json);
    }

    private static final String TAG = "MockDriveCam";
    private final Context ctx;
    private final LifecycleOwner owner;
    private final Listener out;
    private final ExecutorService roadExec = Executors.newSingleThreadExecutor();
    private final ExecutorService drvExec = Executors.newSingleThreadExecutor();
    private ProcessCameraProvider provider;
    private FaceLandmarker face;
    private ObjectDetector objects;
    private Recording recRoad, recDrv;
    private String fileRoad, fileDrv;
    private volatile String previewWhich = "";
    private volatile boolean analyse = true;
    private long lastPose, lastRoad, lastThumbRoad, lastThumbDrv;
    private String status = "{}";

    public CameraEngine(Context ctx, LifecycleOwner owner, Listener out) {
        this.ctx = ctx; this.owner = owner; this.out = out;
    }

    public File videoDir() {
        File d = ctx.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES);
        if (d == null) d = new File(ctx.getFilesDir(), "movies");
        d.mkdirs();
        return d;
    }

    public void setPreview(String which) { previewWhich = which == null ? "" : which; }

    /** Which cameras this phone has and whether it can run both at once. Must run on the main thread. */
    public void capabilities(final Runnable done) {
        withProvider(() -> {
            boolean back = false, front = false, both = false;
            try { back = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA); } catch (Exception ignored) {}
            try { front = provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA); } catch (Exception ignored) {}
            try {
                for (List<androidx.camera.core.CameraInfo> combo : provider.getAvailableConcurrentCameraInfos()) {
                    boolean b = false, f = false;
                    for (androidx.camera.core.CameraInfo ci : combo) {
                        if (ci.getLensFacing() == CameraSelector.LENS_FACING_BACK) b = true;
                        if (ci.getLensFacing() == CameraSelector.LENS_FACING_FRONT) f = true;
                    }
                    if (b && f) both = true;
                }
            } catch (Exception e) { Log.w(TAG, "concurrent check", e); }
            status = String.format(Locale.UK, "{\"back\":%b,\"front\":%b,\"both\":%b}", back, front, both);
            if (done != null) done.run();
        });
    }

    public String lastStatus() { return status; }

    private void withProvider(final Runnable r) {
        if (provider != null) { r.run(); return; }
        final ListenableFuture<ProcessCameraProvider> f = ProcessCameraProvider.getInstance(ctx);
        f.addListener(() -> {
            try { provider = f.get(); r.run(); }
            catch (Exception e) { Log.e(TAG, "provider", e); out.onStatus("{\"error\":\"camera not available\"}"); }
        }, ContextCompat.getMainExecutor(ctx));
    }

    private void loadModels(boolean needFace, boolean needObjects) {
        try {
            if (needFace && face == null) {
                BaseOptions bo = BaseOptions.builder().setModelAssetPath("models/face_landmarker.task").setDelegate(Delegate.CPU).build();
                face = FaceLandmarker.createFromOptions(ctx, FaceLandmarker.FaceLandmarkerOptions.builder()
                        .setBaseOptions(bo).setRunningMode(RunningMode.IMAGE).setNumFaces(1)
                        .setMinFaceDetectionConfidence(0.5f).setMinFacePresenceConfidence(0.5f).build());
            }
        } catch (Exception e) { Log.e(TAG, "face model", e); face = null; }
        try {
            if (needObjects && objects == null) {
                BaseOptions bo = BaseOptions.builder().setModelAssetPath("models/efficientdet_lite0.tflite").setDelegate(Delegate.CPU).build();
                objects = ObjectDetector.createFromOptions(ctx, ObjectDetector.ObjectDetectorOptions.builder()
                        .setBaseOptions(bo).setRunningMode(RunningMode.IMAGE).setMaxResults(15).setScoreThreshold(0.35f)
                        .setCategoryAllowlist(Arrays.asList("car", "truck", "bus", "motorcycle", "bicycle", "person", "traffic light", "stop sign"))
                        .build());
            }
        } catch (Exception e) { Log.e(TAG, "object model", e); objects = null; }
    }

    private ImageAnalysis analysis(final boolean road) {
        ResolutionSelector rs = new ResolutionSelector.Builder()
                .setResolutionStrategy(new ResolutionStrategy(new Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                .build();
        ImageAnalysis a = new ImageAnalysis.Builder().setResolutionSelector(rs)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).build();
        a.setAnalyzer(road ? roadExec : drvExec, img -> {
            try { if (road) analyseRoad(img); else analyseDriver(img); }
            catch (Throwable t) { Log.w(TAG, "analyse", t); }
            finally { img.close(); }
        });
        return a;
    }

    private VideoCapture<Recorder> video() {
        Recorder r = new Recorder.Builder().setQualitySelector(
                QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))).build();
        return VideoCapture.withOutput(r);
    }

    /**
     * Start the cameras. wantRoad = back camera, wantDriver = front camera.
     * record = save MP4 files. Reports what actually started through onStatus.
     */
    public void start(final boolean wantRoad, final boolean wantDriver, final boolean record, final boolean doAnalyse) {
        analyse = doAnalyse;
        withProvider(() -> {
            stopInternal(false);
            roadExec.execute(() -> loadModels(false, wantRoad && doAnalyse));
            drvExec.execute(() -> loadModels(wantDriver && doAnalyse, false));
            final long ts = System.currentTimeMillis();
            String mode = "none";
            VideoCapture<Recorder> vRoad = null, vDrv = null;
            if (wantRoad && wantDriver) {
                // 1) both cameras, both recording  2) both cameras, only the road recorded  3) road only
                for (int attempt = 0; attempt < 2 && mode.equals("none"); attempt++) {
                    try {
                        vRoad = record ? video() : null;
                        vDrv = (record && attempt == 0) ? video() : null;
                        UseCaseGroup.Builder gr = new UseCaseGroup.Builder().addUseCase(analysis(true));
                        if (vRoad != null) gr.addUseCase(vRoad);
                        UseCaseGroup.Builder gd = new UseCaseGroup.Builder().addUseCase(analysis(false));
                        if (vDrv != null) gd.addUseCase(vDrv);
                        List<ConcurrentCamera.SingleCameraConfig> cfg = new ArrayList<>();
                        cfg.add(new ConcurrentCamera.SingleCameraConfig(CameraSelector.DEFAULT_BACK_CAMERA, gr.build(), owner));
                        cfg.add(new ConcurrentCamera.SingleCameraConfig(CameraSelector.DEFAULT_FRONT_CAMERA, gd.build(), owner));
                        provider.bindToLifecycle(cfg);
                        mode = attempt == 0 ? "both" : "both-road-video";
                    } catch (Exception e) {
                        Log.w(TAG, "concurrent attempt " + attempt, e);
                        try { provider.unbindAll(); } catch (Exception ignored) {}
                        vRoad = null; vDrv = null;
                    }
                }
            }
            if (mode.equals("none") && (wantRoad || wantDriver)) {
                boolean useRoad = wantRoad;
                try {
                    VideoCapture<Recorder> v = record ? video() : null;
                    UseCaseGroup.Builder g = new UseCaseGroup.Builder().addUseCase(analysis(useRoad));
                    if (v != null) g.addUseCase(v);
                    provider.bindToLifecycle(owner, useRoad ? CameraSelector.DEFAULT_BACK_CAMERA : CameraSelector.DEFAULT_FRONT_CAMERA, g.build());
                    if (useRoad) vRoad = v; else vDrv = v;
                    mode = useRoad ? "road" : "driver";
                } catch (Exception e) { Log.e(TAG, "single camera", e); mode = "failed"; }
            }
            fileRoad = null; fileDrv = null;
            if (vRoad != null) { fileRoad = "md-" + ts + "-road.mp4"; recRoad = rec(vRoad, fileRoad); }
            if (vDrv != null) { fileDrv = "md-" + ts + "-driver.mp4"; recDrv = rec(vDrv, fileDrv); }
            out.onStatus(String.format(Locale.UK,
                    "{\"mode\":\"%s\",\"road\":%b,\"driver\":%b,\"roadVideo\":%b,\"driverVideo\":%b}",
                    mode, mode.equals("both") || mode.startsWith("both") || mode.equals("road"),
                    mode.startsWith("both") || mode.equals("driver"), fileRoad != null, fileDrv != null));
        });
    }

    @SuppressWarnings("MissingPermission")
    private Recording rec(VideoCapture<Recorder> v, String name) {
        File f = new File(videoDir(), name);
        return v.getOutput().prepareRecording(ctx, new FileOutputOptions.Builder(f).build())
                .start(ContextCompat.getMainExecutor(ctx), (VideoRecordEvent e) -> {
                    if (e instanceof VideoRecordEvent.Finalize && ((VideoRecordEvent.Finalize) e).hasError())
                        Log.w(TAG, "recording error " + ((VideoRecordEvent.Finalize) e).getError());
                });
    }

    /** Stop everything; returns {"road":file|null,"driver":file|null}. Must run on the main thread. */
    public String stop() {
        String r = String.format("{\"road\":%s,\"driver\":%s}",
                fileRoad == null ? "null" : "\"" + fileRoad + "\"", fileDrv == null ? "null" : "\"" + fileDrv + "\"");
        stopInternal(true);
        return r;
    }

    private void stopInternal(boolean clearFiles) {
        try { if (recRoad != null) recRoad.stop(); } catch (Exception ignored) {}
        try { if (recDrv != null) recDrv.stop(); } catch (Exception ignored) {}
        recRoad = null; recDrv = null;
        try { if (provider != null) provider.unbindAll(); } catch (Exception ignored) {}
        if (clearFiles) { fileRoad = null; fileDrv = null; }
    }

    public void shutdown() {
        stopInternal(true);
        roadExec.execute(() -> { try { if (objects != null) objects.close(); } catch (Exception ignored) {} });
        drvExec.execute(() -> { try { if (face != null) face.close(); } catch (Exception ignored) {} });
        roadExec.shutdown(); drvExec.shutdown();
    }

    // ---------- frames ----------

    private Bitmap upright(ImageProxy img) {
        Bitmap b = img.toBitmap();
        int rot = img.getImageInfo().getRotationDegrees();
        if (rot == 0) return b;
        Matrix m = new Matrix(); m.postRotate(rot);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }

    private void thumb(String which, Bitmap b) {
        int w = 360, h = Math.max(1, b.getHeight() * w / b.getWidth());
        Bitmap s = Bitmap.createScaledBitmap(b, w, h, true);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        s.compress(Bitmap.CompressFormat.JPEG, 60, bo);
        out.onThumb(which, "data:image/jpeg;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP));
    }

    private void analyseDriver(ImageProxy img) {
        long now = SystemClock.elapsedRealtime();
        boolean wantThumb = "driver".equals(previewWhich) && now - lastThumbDrv > 450;
        if (now - lastPose < 110 && !wantThumb) return;   // about 8 head readings a second
        Bitmap b = upright(img);
        if (wantThumb) { lastThumbDrv = now; thumb("driver", b); }
        if (now - lastPose < 110 || !analyse || face == null) return;
        lastPose = now;
        FaceLandmarkerResult r = face.detect(new BitmapImageBuilder(b).build());
        long t = System.currentTimeMillis();
        if (r.faceLandmarks().isEmpty()) { out.onPose(t, 0, 0, false); return; }
        List<NormalizedLandmark> lm = r.faceLandmarks().get(0);
        // head direction from the face's own landmarks: nose tip against the outer eye corners
        NormalizedLandmark nose = lm.get(1), eR = lm.get(33), eL = lm.get(263), chin = lm.get(152), brow = lm.get(10);
        float midX = (eR.x() + eL.x()) / 2f, midY = (eR.y() + eL.y()) / 2f;
        float eyeW = (float) Math.hypot(eL.x() - eR.x(), eL.y() - eR.y());
        float faceH = (float) Math.hypot(chin.x() - brow.x(), chin.y() - brow.y());
        if (eyeW < 1e-4 || faceH < 1e-4) { out.onPose(t, 0, 0, false); return; }
        float yaw = (nose.x() - midX) / eyeW;
        float pitch = (nose.y() - midY) / faceH;
        out.onPose(t, yaw, pitch, true);
    }

    private void analyseRoad(ImageProxy img) {
        long now = SystemClock.elapsedRealtime();
        boolean wantThumb = "road".equals(previewWhich) && now - lastThumbRoad > 450;
        if (now - lastRoad < 320 && !wantThumb) return;    // about 3 road readings a second
        Bitmap b = upright(img);
        if (wantThumb) { lastThumbRoad = now; thumb("road", b); }
        if (now - lastRoad < 320 || !analyse || objects == null) return;
        lastRoad = now;
        ObjectDetectorResult r = objects.detect(new BitmapImageBuilder(b).build());
        float W = b.getWidth(), H = b.getHeight();
        JSONArray arr = new JSONArray();
        try {
            for (Detection d : r.detections()) {
                if (d.categories().isEmpty()) continue;
                Category c = d.categories().get(0);
                RectF box = d.boundingBox();
                JSONObject o = new JSONObject();
                o.put("k", c.categoryName());
                o.put("s", Math.round(c.score() * 100) / 100.0);
                o.put("x", Math.round(box.centerX() / W * 1000) / 1000.0);
                o.put("y", Math.round(box.bottom / H * 1000) / 1000.0);
                o.put("w", Math.round(box.width() / W * 1000) / 1000.0);
                o.put("h", Math.round(box.height() / H * 1000) / 1000.0);
                if ("traffic light".equals(c.categoryName())) o.put("c", lightColour(b, box));
                arr.put(o);
            }
        } catch (Exception e) { Log.w(TAG, "road json", e); }
        out.onRoad(System.currentTimeMillis(), arr.toString());
    }

    /** Which lamp is lit: compares bright red, amber and green pixels inside the box. */
    private String lightColour(Bitmap b, RectF box) {
        int x0 = Math.max(0, (int) box.left), y0 = Math.max(0, (int) box.top);
        int x1 = Math.min(b.getWidth(), (int) box.right), y1 = Math.min(b.getHeight(), (int) box.bottom);
        if (x1 - x0 < 3 || y1 - y0 < 5) return "unknown";
        int red = 0, amber = 0, green = 0;
        float[] hsv = new float[3];
        int step = Math.max(1, (x1 - x0) / 12);
        for (int y = y0; y < y1; y += step) for (int x = x0; x < x1; x += step) {
            Color.colorToHSV(b.getPixel(x, y), hsv);
            if (hsv[1] < 0.45f || hsv[2] < 0.55f) continue;
            float hue = hsv[0];
            if (hue < 18 || hue > 340) red++;
            else if (hue < 50) amber++;
            else if (hue > 120 && hue < 200) green++;
        }
        int m = Math.max(red, Math.max(amber, green));
        if (m < 2) return "unknown";
        return m == red ? "red" : m == amber ? "amber" : "green";
    }
}
