package com.pfa.droneplanner.utils;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.Looper;
import android.view.TextureView;

import java.util.concurrent.atomic.AtomicBoolean;

import dji.sdk.base.BaseProduct;
import dji.sdk.camera.VideoFeeder;
import dji.sdk.codec.DJICodecManager;
import dji.sdk.sdkmanager.DJISDKManager;

/**
 * Gestionnaire FPV DronePlanner.
 *
 * Important :
 * - ne change jamais CameraMode ;
 * - ne démarre jamais RECORD_VIDEO ;
 * - ne touche pas aux actions START_TAKE_PHOTO ;
 * - n'interagit pas avec WaypointMissionOperator ;
 * - peut être activé/désactivé indépendamment de la mission.
 *
 * Pour les produits DJI nécessitant correction de distorsion/keyframe,
 * le flux transcodé est utilisé automatiquement.
 */
public final class DroneVideoManager
        implements TextureView.SurfaceTextureListener {

    public enum State {
        OFF,
        WAITING_FOR_ACTIVITY,
        WAITING_FOR_DRONE,
        WAITING_FOR_SURFACE,
        CONNECTING,
        LIVE,
        ERROR
    }

    public interface Listener {
        void onStateChanged(State state, String message);
    }

    private final Context context;
    private final TextureView textureView;
    private final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    private Listener listener;

    private volatile DJICodecManager codecManager;

    private VideoFeeder.VideoFeed videoFeed;

    private final VideoFeeder.VideoDataListener videoDataListener;

    private final AtomicBoolean liveNotified =
            new AtomicBoolean(false);

    private boolean userEnabled = false;
    private boolean activityResumed = false;
    private boolean feedAttached = false;
    private boolean usingTranscodedFeed = false;
    private boolean released = false;

    private State lastState = null;
    private String lastMessage = null;

    public DroneVideoManager(
            Context context,
            TextureView textureView,
            Listener listener
    ) {
        this.context = context;
        this.textureView = textureView;
        this.listener = listener;

        this.videoDataListener =
                new VideoFeeder.VideoDataListener() {
                    @Override
                    public void onReceive(
                            byte[] videoBuffer,
                            int size
                    ) {
                        if (videoBuffer == null || size <= 0) {
                            return;
                        }

                        DJICodecManager codec = codecManager;

                        if (codec != null) {
                            try {
                                codec.sendDataToDecoder(
                                        videoBuffer,
                                        size
                                );
                            } catch (Exception ignored) {
                                // Le prochain buffer pourra être décodé.
                            }
                        }

                        if (liveNotified.compareAndSet(
                                false,
                                true
                        )) {
                            postState(
                                    State.LIVE,
                                    usingTranscodedFeed
                                            ? "Flux video DJI actif - mode transcode"
                                            : "Flux video DJI actif"
                            );
                        }
                    }
                };

        if (this.textureView != null) {
            this.textureView.setSurfaceTextureListener(this);
        }

        postState(
                State.OFF,
                "Video desactivee"
        );
    }

    public boolean isUserEnabled() {
        return userEnabled;
    }

    public State getLastState() {
        return lastState;
    }

    /**
     * Appelé lorsque l'utilisateur active/désactive le FPV.
     */
    public void setUserEnabled(boolean enabled) {
        if (released) {
            return;
        }

        userEnabled = enabled;

        if (!enabled) {
            detachFeed();
            releaseCodec();

            postState(
                    State.OFF,
                    "Video desactivee"
            );
            return;
        }

        sync();
    }

    /**
     * Lifecycle Activity.
     */
    public void onResume() {
        if (released) return;

        activityResumed = true;
        sync();
    }

    /**
     * On arrête uniquement le décodage/affichage vidéo.
     *
     * Cela ne touche pas :
     * - à la mission ;
     * - à la caméra photo ;
     * - au RTH ;
     * - à la télémétrie.
     */
    public void onPause() {
        if (released) return;

        activityResumed = false;

        detachFeed();
        releaseCodec();

        if (userEnabled) {
            postState(
                    State.WAITING_FOR_ACTIVITY,
                    "Flux video suspendu - application en arriere-plan"
            );
        }
    }

    /**
     * À appeler après déconnexion/reconnexion du drone.
     */
    public void refreshSource() {
        if (released || !userEnabled) {
            return;
        }

        detachFeed();
        liveNotified.set(false);

        sync();
    }

    /**
     * Libération définitive.
     */
    public void release() {
        if (released) {
            return;
        }

        released = true;
        userEnabled = false;
        activityResumed = false;

        detachFeed();
        releaseCodec();

        if (textureView != null) {
            textureView.setSurfaceTextureListener(null);
        }

        listener = null;
    }

    private void sync() {
        if (released) {
            return;
        }

        if (!userEnabled) {
            postState(
                    State.OFF,
                    "Video desactivee"
            );
            return;
        }

        if (!activityResumed) {
            postState(
                    State.WAITING_FOR_ACTIVITY,
                    "En attente de l'ecran Mission"
            );
            return;
        }

        BaseProduct product;

        try {
            product =
                    DJISDKManager.getInstance()
                            .getProduct();
        } catch (Exception e) {
            product = null;
        }

        if (product == null || !product.isConnected()) {
            detachFeed();
            releaseCodec();

            postState(
                    State.WAITING_FOR_DRONE,
                    "En attente de la connexion du drone"
            );
            return;
        }

        if (!ensureCodec()) {
            postState(
                    State.WAITING_FOR_SURFACE,
                    "Preparation de la surface video..."
            );
            return;
        }

        if (!feedAttached) {
            attachFeed();
        }

        if (feedAttached && !liveNotified.get()) {
            postState(
                    State.CONNECTING,
                    "Connexion au flux video DJI..."
            );
        }
    }

    /**
     * Sélectionne le flux approprié.
     *
     * MSDK recommande un flux transcodé lorsque la distorsion
     * ou la récupération de keyframe est nécessaire.
     */
    private void attachFeed() {
        if (released || feedAttached) {
            return;
        }

        try {
            VideoFeeder feeder =
                    VideoFeeder.getInstance();

            if (feeder == null) {
                postState(
                        State.ERROR,
                        "VideoFeeder DJI indisponible"
                );
                return;
            }

            boolean transcodedRequired =
                    feeder.isLensDistortionCalibrationNeeded()
                            || feeder.isFetchKeyFrameNeeded();

            VideoFeeder.VideoFeed candidate;

            if (transcodedRequired) {
                candidate =
                        feeder.provideTranscodedVideoFeed();

                usingTranscodedFeed = true;
            } else {
                candidate =
                        feeder.getPrimaryVideoFeed();

                usingTranscodedFeed = false;
            }

            if (candidate == null) {
                postState(
                        State.ERROR,
                        "Aucun flux video DJI disponible"
                );
                return;
            }

            boolean added =
                    candidate.addVideoDataListener(
                            videoDataListener
                    );

            /*
             * addVideoDataListener peut retourner false si le listener
             * était déjà présent. Dans ce cas on vérifie la liste.
             */
            if (!added
                    && !candidate
                    .getListeners()
                    .contains(videoDataListener)) {

                if (usingTranscodedFeed) {
                    try {
                        candidate.destroy();
                    } catch (Exception ignored) {}
                }

                usingTranscodedFeed = false;

                postState(
                        State.ERROR,
                        "Impossible d'attacher le flux video DJI"
                );
                return;
            }

            videoFeed = candidate;
            feedAttached = true;
            liveNotified.set(false);

            postState(
                    State.CONNECTING,
                    usingTranscodedFeed
                            ? "Flux DJI transcode - attente des images..."
                            : "Flux DJI principal - attente des images..."
            );

        } catch (Exception e) {
            detachFeed();

            postState(
                    State.ERROR,
                    "Erreur video DJI : "
                            + safeMessage(e)
            );
        }
    }

    private void detachFeed() {
        VideoFeeder.VideoFeed current =
                videoFeed;

        boolean ownedTranscodedFeed =
                usingTranscodedFeed;

        videoFeed = null;
        feedAttached = false;
        usingTranscodedFeed = false;
        liveNotified.set(false);

        if (current == null) {
            return;
        }

        try {
            current.removeVideoDataListener(
                    videoDataListener
            );
        } catch (Exception ignored) {}

        /*
         * On détruit uniquement le feed transcodé créé par DronePlanner.
         * On ne détruit jamais le PrimaryVideoFeed global DJI.
         */
        if (ownedTranscodedFeed) {
            try {
                current.destroy();
            } catch (Exception ignored) {}
        }
    }

    private boolean ensureCodec() {
        if (codecManager != null) {
            return true;
        }

        if (textureView == null
                || !textureView.isAvailable()) {
            return false;
        }

        SurfaceTexture surfaceTexture =
                textureView.getSurfaceTexture();

        if (surfaceTexture == null) {
            return false;
        }

        int width = textureView.getWidth();
        int height = textureView.getHeight();

        if (width <= 0 || height <= 0) {
            return false;
        }

        try {
            codecManager =
                    new DJICodecManager(
                            context,
                            surfaceTexture,
                            width,
                            height
                    );

            return true;

        } catch (Exception e) {
            codecManager = null;

            postState(
                    State.ERROR,
                    "Decodeur video DJI indisponible : "
                            + safeMessage(e)
            );

            return false;
        }
    }

    private void recreateCodec(
            SurfaceTexture surfaceTexture,
            int width,
            int height
    ) {
        releaseCodec();

        if (!userEnabled
                || !activityResumed
                || released
                || surfaceTexture == null
                || width <= 0
                || height <= 0) {
            return;
        }

        try {
            codecManager =
                    new DJICodecManager(
                            context,
                            surfaceTexture,
                            width,
                            height
                    );

            liveNotified.set(false);

        } catch (Exception e) {
            codecManager = null;

            postState(
                    State.ERROR,
                    "Impossible de creer le decodeur DJI : "
                            + safeMessage(e)
            );
        }
    }

    private void releaseCodec() {
        DJICodecManager codec =
                codecManager;

        codecManager = null;

        if (codec == null) {
            return;
        }

        try {
            codec.cleanSurface();
        } catch (Exception ignored) {}

        try {
            codec.destroyCodec();
        } catch (Exception ignored) {}
    }

    private String safeMessage(Exception e) {
        if (e == null) {
            return "erreur inconnue";
        }

        String message = e.getMessage();

        if (message == null
                || message.trim().isEmpty()) {
            return e.getClass().getSimpleName();
        }

        return message;
    }

    private void postState(
            State state,
            String message
    ) {
        mainHandler.post(() -> {
            if (released && state != State.OFF) {
                return;
            }

            if (state == lastState
                    && message != null
                    && message.equals(lastMessage)) {
                return;
            }

            lastState = state;
            lastMessage = message;

            Listener currentListener =
                    listener;

            if (currentListener != null) {
                currentListener.onStateChanged(
                        state,
                        message
                );
            }
        });
    }

    @Override
    public void onSurfaceTextureAvailable(
            SurfaceTexture surface,
            int width,
            int height
    ) {
        if (!userEnabled
                || !activityResumed
                || released) {
            return;
        }

        recreateCodec(
                surface,
                width,
                height
        );

        sync();
    }

    @Override
    public void onSurfaceTextureSizeChanged(
            SurfaceTexture surface,
            int width,
            int height
    ) {
        if (!userEnabled
                || !activityResumed
                || released) {
            return;
        }

        recreateCodec(
                surface,
                width,
                height
        );
    }

    @Override
    public boolean onSurfaceTextureDestroyed(
            SurfaceTexture surface
    ) {
        releaseCodec();

        if (userEnabled && !released) {
            postState(
                    State.WAITING_FOR_SURFACE,
                    "Surface video indisponible"
            );
        }

        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(
            SurfaceTexture surface
    ) {
        // Pas de traitement frame-by-frame ici.
    }
}