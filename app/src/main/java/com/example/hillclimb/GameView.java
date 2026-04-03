package com.example.hillclimb;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.Random;

public class GameView extends SurfaceView implements SurfaceHolder.Callback, Runnable {

    // ─── Game States ──────────────────────────────────────────────────────────
    private static final int STATE_PLAYING   = 0;
    private static final int STATE_GAME_OVER = 1;

    // ─── Physics ──────────────────────────────────────────────────────────────
    private static final float GRAVITY         = 0.55f;
    private static final float ENGINE_POWER    = 0.28f;
    private static final float BRAKE_POWER     = 0.22f;
    private static final float FRICTION        = 0.985f;
    private static final float MAX_SPEED       = 16f;
    private static final float FUEL_BURN_RATE  = 0.045f;
    private static final float WHEEL_RADIUS    = 28f;
    private static final float CAR_HALF_WIDTH  = 60f;   // half-width along body axis
    private static final float BODY_HEIGHT_OFF = 55f;   // terrain → body-centre offset
    private static final float FLIP_THRESHOLD  = 2.1f;  // radians before game-over

    // ─── Terrain ──────────────────────────────────────────────────────────────
    private static final int   SEG_WIDTH       = 50;
    private static final int   INITIAL_SEGS    = 300;
    private static final int   EXTEND_CHUNK    = 120;
    private static final int   MAX_SEGS        = 12000;

    // ─── Screen ───────────────────────────────────────────────────────────────
    private int   screenW, screenH;
    private boolean sizeReady = false;

    // ─── Threading ────────────────────────────────────────────────────────────
    private final SurfaceHolder holder;
    private Thread  gameThread;
    private volatile boolean running  = false;
    private volatile boolean paused   = false;

    // ─── Game State ───────────────────────────────────────────────────────────
    private int gameState = STATE_PLAYING;

    // ─── Vehicle ──────────────────────────────────────────────────────────────
    private float carX, carY;          // body-centre world position
    private float carVX   = 0;         // velocity along X (world)
    private float carAngle = 0;        // body tilt (radians)
    private float carAngVel = 0;
    private float wheelRot = 0;        // wheel spin angle
    private boolean flipped = false;

    // ─── Camera ───────────────────────────────────────────────────────────────
    private float camX = 0;

    // ─── Controls ─────────────────────────────────────────────────────────────
    private boolean gasDown   = false;
    private boolean brakeDown = false;
    private int     gasPtrId  = -1;
    private int     brkPtrId  = -1;
    private RectF   gasRect, brakeRect;

    // ─── Fuel & Collectibles ──────────────────────────────────────────────────
    private float fuel     = 100f;
    private int   coins    = 0;
    private int   diamonds = 0;
    private float distanceM = 0;
    private int   score    = 0;
    private int   highScore = 0;
    private float rpm   = 0;
    private float boost = 0;

    // ─── Terrain Arrays ───────────────────────────────────────────────────────
    private float[] txArr = new float[MAX_SEGS];
    private float[] tyArr = new float[MAX_SEGS];
    private int     tSize = 0;

    // ─── Collectibles ─────────────────────────────────────────────────────────
    private final ArrayList<Collectible> items = new ArrayList<>();

    // ─── Clouds ───────────────────────────────────────────────────────────────
    private static final int NUM_CLOUDS = 10;
    private float[] clX = new float[NUM_CLOUDS];
    private float[] clY = new float[NUM_CLOUDS];
    private float[] clW = new float[NUM_CLOUDS];
    private float[] clH = new float[NUM_CLOUDS];

    // ─── Paints (allocated once) ──────────────────────────────────────────────
    private Paint pSky, pGround, pGrass, pGrassBlade;
    private Paint pCarBody, pCarRoof, pCarWindow, pCarLight;
    private Paint pWheel, pWheelRim, pWheelSpoke, pWheelHub;
    private Paint pHead, pHelmet, pRearLight;
    private Paint pGasBtn, pBrkBtn, pBtnText;
    private Paint pGaugeBg, pGaugeTrack, pGaugeVal, pGaugeNeedle, pGaugeDot, pGaugeLabel;
    private Paint pHudBg, pFuelBarBg, pFuelBar, pText, pTextBold, pTextSmall;
    private Paint pCoin, pCoinOutline, pCoinVal;
    private Paint pDiamond, pDiamShine;
    private Paint pFuelCan, pFuelCanDark, pFuelLabel;
    private Paint pCloud;
    private Paint pOverlay, pGoBg, pGoBorder, pGoTitle, pGoReason, pGoStat, pGoScore;
    private Paint pRestartBg, pRestartText;
    private Paint pGrassFill;
    private Paint pSkyGrad;

    // ─── Misc ─────────────────────────────────────────────────────────────────
    private final Random rng = new Random();
    private SharedPreferences prefs;
    private long lastTimeMs = 0;

    // ═════════════════════════════════════════════════════════════════════════
    //  Constructor
    // ═════════════════════════════════════════════════════════════════════════
    public GameView(Context context) {
        super(context);
        holder = getHolder();
        holder.addCallback(this);
        prefs = context.getSharedPreferences("HillClimb", Context.MODE_PRIVATE);
        highScore = prefs.getInt("highScore", 0);
        buildPaints();
        setFocusable(true);
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  Paint initialisation
    // ═════════════════════════════════════════════════════════════════════════
    private void buildPaints() {
        pSky = makeFill(Color.rgb(100, 180, 255));

        pGround = makeFill(Color.rgb(120, 75, 30));
        pGround.setAntiAlias(true);

        pGrass = new Paint();
        pGrass.setColor(Color.rgb(50, 160, 50));
        pGrass.setStyle(Paint.Style.STROKE);
        pGrass.setStrokeWidth(5f);
        pGrass.setAntiAlias(true);

        pGrassBlade = new Paint();
        pGrassBlade.setColor(Color.rgb(30, 130, 30));
        pGrassBlade.setStyle(Paint.Style.STROKE);
        pGrassBlade.setStrokeWidth(2f);
        pGrassBlade.setAntiAlias(true);

        pGrassFill = makeFill(Color.rgb(45, 150, 45));
        pGrassFill.setAntiAlias(true);

        // Car paints
        pCarBody   = makeFill(Color.rgb(210, 40, 40));
        pCarBody.setAntiAlias(true);
        pCarRoof   = makeFill(Color.rgb(170, 25, 25));
        pCarRoof.setAntiAlias(true);
        pCarWindow = makeFill(Color.rgb(140, 210, 255));
        pCarWindow.setAntiAlias(true);
        pCarLight  = makeFill(Color.YELLOW);
        pCarLight.setAntiAlias(true);
        pRearLight = makeFill(Color.rgb(255, 60, 60));
        pRearLight.setAntiAlias(true);

        pHead   = makeFill(Color.rgb(255, 220, 175));
        pHead.setAntiAlias(true);
        pHelmet = makeFill(Color.rgb(255, 90, 0));
        pHelmet.setAntiAlias(true);

        pWheel = makeFill(Color.rgb(25, 25, 25));
        pWheel.setAntiAlias(true);
        pWheelRim = makeFill(Color.LTGRAY);
        pWheelRim.setAntiAlias(true);
        pWheelSpoke = new Paint();
        pWheelSpoke.setColor(Color.GRAY);
        pWheelSpoke.setStyle(Paint.Style.STROKE);
        pWheelSpoke.setStrokeWidth(3f);
        pWheelSpoke.setAntiAlias(true);
        pWheelHub = makeFill(Color.DKGRAY);
        pWheelHub.setAntiAlias(true);

        // Buttons
        pGasBtn  = makeFill(Color.argb(200, 30, 160, 30));
        pGasBtn.setAntiAlias(true);
        pBrkBtn  = makeFill(Color.argb(200, 160, 30, 30));
        pBrkBtn.setAntiAlias(true);
        pBtnText = new Paint();
        pBtnText.setColor(Color.WHITE);
        pBtnText.setTextAlign(Paint.Align.CENTER);
        pBtnText.setFakeBoldText(true);
        pBtnText.setAntiAlias(true);

        // Gauge
        pGaugeBg     = makeFill(Color.argb(190, 20, 20, 20));
        pGaugeBg.setAntiAlias(true);
        pGaugeTrack  = new Paint();
        pGaugeTrack.setColor(Color.rgb(55, 55, 55));
        pGaugeTrack.setStyle(Paint.Style.STROKE);
        pGaugeTrack.setStrokeWidth(9f);
        pGaugeTrack.setAntiAlias(true);
        pGaugeVal    = new Paint();
        pGaugeVal.setStyle(Paint.Style.STROKE);
        pGaugeVal.setStrokeWidth(9f);
        pGaugeVal.setAntiAlias(true);
        pGaugeNeedle = new Paint();
        pGaugeNeedle.setColor(Color.WHITE);
        pGaugeNeedle.setStyle(Paint.Style.STROKE);
        pGaugeNeedle.setStrokeWidth(3f);
        pGaugeNeedle.setStrokeCap(Paint.Cap.ROUND);
        pGaugeNeedle.setAntiAlias(true);
        pGaugeDot    = makeFill(Color.WHITE);
        pGaugeDot.setAntiAlias(true);
        pGaugeLabel  = new Paint();
        pGaugeLabel.setColor(Color.LTGRAY);
        pGaugeLabel.setTextAlign(Paint.Align.CENTER);
        pGaugeLabel.setAntiAlias(true);

        // HUD text
        pHudBg = makeFill(Color.argb(160, 0, 0, 0));
        pHudBg.setAntiAlias(true);
        pFuelBarBg = makeFill(Color.rgb(50, 50, 50));
        pFuelBarBg.setAntiAlias(true);
        pFuelBar = makeFill(Color.GREEN);
        pFuelBar.setAntiAlias(true);
        pText = new Paint();
        pText.setColor(Color.WHITE);
        pText.setAntiAlias(true);
        pTextBold = new Paint();
        pTextBold.setColor(Color.WHITE);
        pTextBold.setFakeBoldText(true);
        pTextBold.setAntiAlias(true);
        pTextSmall = new Paint();
        pTextSmall.setColor(Color.LTGRAY);
        pTextSmall.setAntiAlias(true);

        // Collectible paints
        pCoin = makeFill(Color.rgb(255, 215, 0));
        pCoin.setAntiAlias(true);
        pCoinOutline = new Paint();
        pCoinOutline.setColor(Color.rgb(180, 140, 0));
        pCoinOutline.setStyle(Paint.Style.STROKE);
        pCoinOutline.setStrokeWidth(2.5f);
        pCoinOutline.setAntiAlias(true);
        pCoinVal = new Paint();
        pCoinVal.setColor(Color.WHITE);
        pCoinVal.setTextAlign(Paint.Align.CENTER);
        pCoinVal.setFakeBoldText(true);
        pCoinVal.setAntiAlias(true);

        pDiamond = makeFill(Color.rgb(80, 170, 255));
        pDiamond.setAntiAlias(true);
        pDiamShine = makeFill(Color.argb(160, 200, 240, 255));
        pDiamShine.setAntiAlias(true);

        pFuelCan = makeFill(Color.rgb(200, 30, 30));
        pFuelCan.setAntiAlias(true);
        pFuelCanDark = makeFill(Color.rgb(140, 15, 15));
        pFuelCanDark.setAntiAlias(true);
        pFuelLabel = new Paint();
        pFuelLabel.setColor(Color.WHITE);
        pFuelLabel.setTextAlign(Paint.Align.CENTER);
        pFuelLabel.setFakeBoldText(true);
        pFuelLabel.setAntiAlias(true);

        pCloud = makeFill(Color.argb(230, 255, 255, 255));
        pCloud.setAntiAlias(true);

        // Game-over
        pOverlay    = makeFill(Color.argb(175, 0, 0, 0));
        pGoBg       = makeFill(Color.rgb(22, 22, 40));
        pGoBg.setAntiAlias(true);
        pGoBorder   = new Paint();
        pGoBorder.setColor(Color.rgb(200, 155, 40));
        pGoBorder.setStyle(Paint.Style.STROKE);
        pGoBorder.setStrokeWidth(3f);
        pGoBorder.setAntiAlias(true);
        pGoTitle    = new Paint();
        pGoTitle.setColor(Color.rgb(255, 60, 60));
        pGoTitle.setFakeBoldText(true);
        pGoTitle.setTextAlign(Paint.Align.CENTER);
        pGoTitle.setAntiAlias(true);
        pGoReason   = new Paint();
        pGoReason.setColor(Color.LTGRAY);
        pGoReason.setTextAlign(Paint.Align.CENTER);
        pGoReason.setAntiAlias(true);
        pGoStat     = new Paint();
        pGoStat.setColor(Color.WHITE);
        pGoStat.setTextAlign(Paint.Align.CENTER);
        pGoStat.setAntiAlias(true);
        pGoScore    = new Paint();
        pGoScore.setColor(Color.YELLOW);
        pGoScore.setFakeBoldText(true);
        pGoScore.setTextAlign(Paint.Align.CENTER);
        pGoScore.setAntiAlias(true);
        pRestartBg  = makeFill(Color.rgb(40, 150, 40));
        pRestartBg.setAntiAlias(true);
        pRestartText = new Paint();
        pRestartText.setColor(Color.WHITE);
        pRestartText.setFakeBoldText(true);
        pRestartText.setTextAlign(Paint.Align.CENTER);
        pRestartText.setAntiAlias(true);

        pSkyGrad = new Paint();
        pSkyGrad.setAntiAlias(true);
    }

    private Paint makeFill(int color) {
        Paint p = new Paint();
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);
        return p;
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  Game initialisation
    // ═════════════════════════════════════════════════════════════════════════
    private void initGame() {
        buildTerrainFromScratch();
        carX     = txArr[4] + SEG_WIDTH / 2f;
        carY     = terrainY(carX) - BODY_HEIGHT_OFF;
        carVX    = 0;
        carAngle = 0;
        carAngVel = 0;
        wheelRot = 0;
        flipped  = false;

        fuel     = 100f;
        coins    = 0;
        diamonds = 0;
        distanceM = 0;
        score    = 0;
        rpm      = 0;
        boost    = 0;

        camX = carX - screenW / 3f;

        items.clear();
        spawnCollectibles(4, tSize - 4);
        spawnClouds();

        float btnH = screenH * 0.22f;
        float btnW = screenW * 0.20f;
        float btnY = screenH - btnH - 14;
        brakeRect = new RectF(16, btnY, 16 + btnW, btnY + btnH);
        gasRect   = new RectF(screenW - 16 - btnW, btnY, screenW - 16, btnY + btnH);

        gameState = STATE_PLAYING;
        lastTimeMs = System.currentTimeMillis();
    }

    // ─── Terrain ──────────────────────────────────────────────────────────────
    private void buildTerrainFromScratch() {
        tSize = 0;
        float baseY = screenH * 0.58f;
        appendTerrainPoints(0, INITIAL_SEGS, baseY);
        // Flat start (first 6 segments)
        for (int i = 0; i < 6 && i < tSize; i++) {
            tyArr[i] = baseY;
        }
        smoothTerrain(0, tSize);
    }

    private void appendTerrainPoints(int startSeg, int count, float baseY) {
        for (int i = 0; i < count && tSize < MAX_SEGS; i++) {
            int seg = startSeg + i;
            float wx = seg * SEG_WIDTH;
            float x  = wx / 1200f;
            float y  = baseY
                     + (float)(Math.sin(x * 2.3)  * 85)
                     + (float)(Math.sin(x * 4.1)  * 50)
                     + (float)(Math.sin(x * 7.9 + 1.4) * 28)
                     + (float)(Math.sin(x * 0.6)  * 110)
                     + (rng.nextFloat() - 0.5f) * 22;
            y = clamp(y, screenH * 0.28f, screenH * 0.82f);
            txArr[tSize] = wx;
            tyArr[tSize] = y;
            tSize++;
        }
    }

    private void smoothTerrain(int from, int to) {
        for (int pass = 0; pass < 4; pass++) {
            for (int i = Math.max(1, from); i < to - 1; i++) {
                tyArr[i] = (tyArr[i - 1] + tyArr[i] * 2 + tyArr[i + 1]) / 4f;
            }
        }
    }

    private void extendTerrain() {
        if (tSize >= MAX_SEGS - EXTEND_CHUNK) return;
        int firstNewSeg = tSize; // segment index of next point
        int actualSeg   = (int)(txArr[tSize - 1] / SEG_WIDTH) + 1;
        float baseY = screenH * 0.58f;
        appendTerrainPoints(actualSeg, EXTEND_CHUNK, baseY);
        smoothTerrain(firstNewSeg - 2, tSize);
        spawnCollectibles(firstNewSeg + 2, tSize - 3);
    }

    // Interpolated terrain Y at world-x
    private float terrainY(float wx) {
        if (wx <= txArr[0]) return tyArr[0];
        if (wx >= txArr[tSize - 1]) return tyArr[tSize - 1];
        int idx = (int)(wx / SEG_WIDTH);
        if (idx >= tSize - 1) idx = tSize - 2;
        float t = (wx - txArr[idx]) / SEG_WIDTH;
        return tyArr[idx] * (1 - t) + tyArr[idx + 1] * t;
    }

    // Terrain angle (slope) at world-x
    private float terrainAngle(float wx) {
        float d  = 8f;
        float y1 = terrainY(wx - d);
        float y2 = terrainY(wx + d);
        return (float) Math.atan2(y2 - y1, 2 * d);
    }

    // ─── Collectibles ─────────────────────────────────────────────────────────
    private void spawnCollectibles(int fromIdx, int toIdx) {
        for (int i = fromIdx; i < toIdx; i += 2) {
            float cx = txArr[i] + SEG_WIDTH * 0.5f;
            float cy = terrainY(cx);
            float roll = rng.nextFloat() * 100f;
            if (roll < 14f) {
                int vr = rng.nextInt(100);
                int val = vr < 50 ? 5 : vr < 80 ? 25 : vr < 95 ? 100 : 500;
                items.add(new Collectible(cx, cy - 55 - rng.nextFloat() * 35, Collectible.COIN, val));
            } else if (roll < 17f) {
                items.add(new Collectible(cx, cy - 65 - rng.nextFloat() * 35, Collectible.DIAMOND, 50));
            } else if (roll < 19.5f) {
                items.add(new Collectible(cx, cy - 50, Collectible.FUEL, 30));
            }
        }
    }

    // ─── Clouds ───────────────────────────────────────────────────────────────
    private void spawnClouds() {
        for (int i = 0; i < NUM_CLOUDS; i++) {
            clX[i] = camX + rng.nextFloat() * screenW * 2.5f;
            clY[i] = 40 + rng.nextFloat() * screenH * 0.30f;
            clW[i] = 70  + rng.nextFloat() * 90;
            clH[i] = 35  + rng.nextFloat() * 40;
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  Game Loop
    // ═════════════════════════════════════════════════════════════════════════
    @Override
    public void run() {
        while (running) {
            if (paused) {
                try { Thread.sleep(50); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                continue;
            }
            long now    = System.currentTimeMillis();
            float dtMs  = Math.min(now - lastTimeMs, 50);
            lastTimeMs  = now;
            float dt    = dtMs / 16.67f; // 1.0 = one 60-FPS frame

            update(dt);

            Canvas canvas = holder.lockCanvas();
            if (canvas != null) {
                renderFrame(canvas);
                holder.unlockCanvasAndPost(canvas);
            }

            long elapsed = System.currentTimeMillis() - now;
            long sleep   = 16 - elapsed;
            if (sleep > 0) {
                try { Thread.sleep(sleep); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  Update
    // ═════════════════════════════════════════════════════════════════════════
    private void update(float dt) {
        if (gameState != STATE_PLAYING || !sizeReady) return;

        float slope = terrainAngle(carX);
        float slopeSin = (float) Math.sin(slope);
        float slopeCos = (float) Math.cos(slope);

        // Engine / Brake
        if (gasDown && fuel > 0) {
            carVX += ENGINE_POWER * slopeCos * dt;
            fuel  -= FUEL_BURN_RATE * dt;
            rpm    = Math.min(100f, rpm + 4f * dt);
            boost  = Math.min(100f, boost + 0.8f * dt);
        } else {
            rpm = Math.max(0f, rpm - 3f * dt);
        }

        if (brakeDown) {
            float dir = carVX > 0 ? -1f : 0.3f;
            carVX += dir * BRAKE_POWER * dt;
            boost  = Math.max(0f, boost - 2f * dt);
        }

        // Gravity component along slope
        carVX -= slopeSin * GRAVITY * dt;

        // Rolling friction
        if (!gasDown) carVX *= (float) Math.pow(FRICTION, dt);

        // Clamp speed
        carVX = clamp(carVX, -MAX_SPEED * 0.4f, MAX_SPEED);

        // Move
        carX += carVX * dt;
        carX  = Math.max(0, carX);

        // Snap Y to terrain
        float ty = terrainY(carX);
        carY = ty - BODY_HEIGHT_OFF;

        // Tilt angle: smoothly follow terrain slope
        float targetAngle = slope;
        carAngle += (targetAngle - carAngle) * 0.18f * dt;
        carAngle  = clamp(carAngle, -(float)Math.PI, (float)Math.PI);

        // Wheel spin
        wheelRot += carVX * 0.11f * dt;

        // Camera smoothly follows
        float targetCamX = carX - screenW * 0.32f;
        camX += (targetCamX - camX) * 0.12f * dt;

        // Distance & score
        float newDist = carX / 100f;
        if (newDist > distanceM) distanceM = newDist;
        score = (int)(distanceM * 12) + coins * 4 + diamonds * 55;

        // Boost decay
        if (!gasDown) boost = Math.max(0f, boost - 0.6f * dt);

        // Fuel empty?
        if (fuel <= 0) {
            fuel = 0f;
            endGame(false);
            return;
        }

        // Flip check: if carAngle is very steep (car almost upside-down)
        if (Math.abs(carAngle) > FLIP_THRESHOLD) {
            endGame(true);
            return;
        }

        // Collectibles
        collectNearby();

        // Cull far-behind collectibles
        Iterator<Collectible> it = items.iterator();
        while (it.hasNext()) {
            Collectible c = it.next();
            if (c.collected && c.wx < camX - 300) it.remove();
        }

        // Extend terrain if needed
        if (carX > txArr[tSize - 1] - screenW * 1.5f) extendTerrain();

        // Clouds drift
        for (int i = 0; i < NUM_CLOUDS; i++) {
            clX[i] -= 0.4f * dt;
            if (clX[i] + clW[i] < camX - 50) {
                clX[i] = camX + screenW + rng.nextFloat() * 500;
                clY[i] = 40 + rng.nextFloat() * screenH * 0.30f;
            }
        }
    }

    private void collectNearby() {
        float r = 45f;
        for (Collectible c : items) {
            if (c.collected) continue;
            float dx = c.wx - carX;
            float dy = c.wy - carY;
            if (dx * dx + dy * dy < (r + c.radius) * (r + c.radius)) {
                c.collected = true;
                switch (c.type) {
                    case Collectible.COIN:    coins    += c.value; break;
                    case Collectible.DIAMOND: diamonds += c.value; break;
                    case Collectible.FUEL:    fuel = Math.min(100f, fuel + 28f); break;
                }
            }
        }
    }

    private void endGame(boolean wasFlip) {
        flipped   = wasFlip;
        gameState = STATE_GAME_OVER;
        if (score > highScore) {
            highScore = score;
            prefs.edit().putInt("highScore", highScore).apply();
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  Draw
    // ═════════════════════════════════════════════════════════════════════════
    private void renderFrame(Canvas canvas) {
        if (!sizeReady) { canvas.drawColor(Color.BLACK); return; }

        // Sky gradient
        pSkyGrad.setShader(new LinearGradient(0, 0, 0, screenH * 0.65f,
                Color.rgb(60, 140, 255), Color.rgb(160, 220, 255), Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, screenW, screenH, pSkyGrad);

        drawClouds(canvas);
        drawTerrain(canvas);
        drawItems(canvas);
        drawCar(canvas);
        drawHUD(canvas);
        drawControls(canvas);

        if (gameState == STATE_GAME_OVER) drawGameOver(canvas);
    }

    // ─── Clouds ───────────────────────────────────────────────────────────────
    private void drawClouds(Canvas canvas) {
        for (int i = 0; i < NUM_CLOUDS; i++) {
            float sx = clX[i] - camX;
            float sy = clY[i];
            float w  = clW[i];
            float h  = clH[i];
            canvas.drawOval(sx - w, sy - h * 0.55f, sx + w, sy + h * 0.55f, pCloud);
            canvas.drawOval(sx - w * 0.65f, sy - h, sx + w * 0.55f, sy + h * 0.25f, pCloud);
            canvas.drawOval(sx - w * 0.15f, sy - h * 1.15f, sx + w * 0.75f, sy + h * 0.1f, pCloud);
        }
    }

    // ─── Terrain ──────────────────────────────────────────────────────────────
    private void drawTerrain(Canvas canvas) {
        int si = Math.max(0, (int)(camX / SEG_WIDTH) - 1);
        int ei = Math.min(tSize - 1, (int)((camX + screenW) / SEG_WIDTH) + 2);
        if (si >= ei) return;

        Path groundPath = new Path();
        groundPath.moveTo(txArr[si] - camX, tyArr[si]);
        for (int i = si + 1; i <= ei; i++) {
            groundPath.lineTo(txArr[i] - camX, tyArr[i]);
        }
        groundPath.lineTo(txArr[ei] - camX, screenH + 10);
        groundPath.lineTo(txArr[si]  - camX, screenH + 10);
        groundPath.close();
        canvas.drawPath(groundPath, pGround);

        // Grass strip on top
        for (int i = si; i < ei; i++) {
            float x1 = txArr[i]     - camX;
            float y1 = tyArr[i];
            float x2 = txArr[i + 1] - camX;
            float y2 = tyArr[i + 1];
            canvas.drawLine(x1, y1, x2, y2, pGrass);
        }

        // Grass blades
        for (int i = si; i < ei; i += 2) {
            float wx = txArr[i];
            float sx = wx - camX;
            float sy = tyArr[i];
            float ang = terrainAngle(wx);
            float perpX = -(float) Math.sin(ang);
            float perpY =  (float) Math.cos(ang);
            float len = 10 + rng.nextFloat() * 4;
            canvas.drawLine(sx, sy, sx + perpX * len, sy - perpY * len, pGrassBlade);
        }
    }

    // ─── Items ────────────────────────────────────────────────────────────────
    private void drawItems(Canvas canvas) {
        for (Collectible c : items) {
            if (c.collected) continue;
            float sx = c.wx - camX;
            float sy = c.wy;
            if (sx < -60 || sx > screenW + 60) continue;
            switch (c.type) {
                case Collectible.COIN:    drawCoin(canvas, sx, sy, c.value); break;
                case Collectible.DIAMOND: drawDiamond(canvas, sx, sy);       break;
                case Collectible.FUEL:    drawFuelCan(canvas, sx, sy);       break;
            }
        }
    }

    private void drawCoin(Canvas canvas, float x, float y, int value) {
        float r = value >= 100 ? 21 : value >= 25 ? 17 : 13;
        pCoin.setColor(value >= 500 ? Color.rgb(255, 110, 0)
                     : value >= 100 ? Color.rgb(255, 200, 0)
                     :                Color.rgb(255, 215, 0));
        canvas.drawCircle(x, y, r, pCoin);
        canvas.drawCircle(x, y, r, pCoinOutline);
        pCoinVal.setTextSize(r * 0.95f);
        String lbl = value >= 1000 ? "K" : String.valueOf(value);
        canvas.drawText(lbl, x, y + r * 0.38f, pCoinVal);
    }

    private void drawDiamond(Canvas canvas, float x, float y) {
        Path p = new Path();
        p.moveTo(x,       y - 22);
        p.lineTo(x + 16,  y);
        p.lineTo(x,       y + 22);
        p.lineTo(x - 16,  y);
        p.close();
        canvas.drawPath(p, pDiamond);
        // shine facet
        Path shine = new Path();
        shine.moveTo(x - 6,  y - 20);
        shine.lineTo(x + 6,  y - 11);
        shine.lineTo(x,      y -  9);
        shine.close();
        canvas.drawPath(shine, pDiamShine);
    }

    private void drawFuelCan(Canvas canvas, float x, float y) {
        canvas.drawRoundRect(x - 14, y - 24, x + 14, y + 16, 5, 5, pFuelCan);
        // handle
        pFuelCanDark.setStyle(Paint.Style.STROKE);
        pFuelCanDark.setStrokeWidth(3.5f);
        canvas.drawRoundRect(x - 7, y - 36, x + 7, y - 24, 4, 4, pFuelCanDark);
        pFuelCanDark.setStyle(Paint.Style.FILL);
        // spout
        canvas.drawRect(x + 12, y - 30, x + 21, y - 22, pFuelCan);
        // label
        pFuelLabel.setTextSize(16f);
        canvas.drawText("F", x, y + 7, pFuelLabel);
    }

    // ─── Car ──────────────────────────────────────────────────────────────────
    private void drawCar(Canvas canvas) {
        float sx = carX - camX;
        float sy = carY;

        // Wheel positions
        float cosa = (float) Math.cos(carAngle);
        float sina  = (float) Math.sin(carAngle);
        float rearSx  = sx - cosa * CAR_HALF_WIDTH;
        float rearSy  = sy - sina * CAR_HALF_WIDTH + 28;
        float frontSx = sx + cosa * CAR_HALF_WIDTH;
        float frontSy = sy + sina * CAR_HALF_WIDTH + 28;

        // Draw rear wheel first (behind body)
        drawWheel(canvas, rearSx, rearSy);

        // Body
        canvas.save();
        canvas.translate(sx, sy);
        canvas.rotate((float) Math.toDegrees(carAngle));

        // Chassis
        canvas.drawRoundRect(-68, -32, 68, 14, 14, 14, pCarBody);

        // Roof / cabin
        Path roof = new Path();
        roof.moveTo(-42, -32);
        roof.lineTo(-22, -72);
        roof.lineTo( 32, -72);
        roof.lineTo( 62, -32);
        roof.close();
        canvas.drawPath(roof, pCarRoof);

        // Window
        Path win = new Path();
        win.moveTo(-30, -32);
        win.lineTo(-14, -65);
        win.lineTo( 26, -65);
        win.lineTo( 52, -32);
        win.close();
        canvas.drawPath(win, pCarWindow);

        // Headlight
        canvas.drawCircle(64, -14, 9, pCarLight);
        // Rear light
        canvas.drawRect(-70, -26, -60, -10, pRearLight);

        // Driver head
        canvas.drawCircle(8, -82, 17, pHead);
        // Helmet
        canvas.drawArc(new RectF(-9, -100, 25, -68), 180, 180, true, pHelmet);

        canvas.restore();

        // Front wheel (in front of body)
        drawWheel(canvas, frontSx, frontSy);
    }

    private void drawWheel(Canvas canvas, float cx, float cy) {
        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate((float) Math.toDegrees(wheelRot));
        canvas.drawCircle(0, 0, WHEEL_RADIUS, pWheel);
        canvas.drawCircle(0, 0, WHEEL_RADIUS * 0.52f, pWheelRim);
        for (int i = 0; i < 5; i++) {
            float a = (float)(i * Math.PI * 2 / 5);
            canvas.drawLine(0, 0,
                    (float) Math.cos(a) * WHEEL_RADIUS * 0.48f,
                    (float) Math.sin(a) * WHEEL_RADIUS * 0.48f,
                    pWheelSpoke);
        }
        canvas.drawCircle(0, 0, 6, pWheelHub);
        canvas.restore();
    }

    // ─── HUD ──────────────────────────────────────────────────────────────────
    private void drawHUD(Canvas canvas) {
        // Fuel panel
        canvas.drawRoundRect(10, 10, 340, 115, 14, 14, pHudBg);

        // Fuel icon
        pFuelCan.setColor(Color.rgb(200, 30, 30));
        canvas.drawRoundRect(18, 20, 48, 50, 5, 5, pFuelCan);
        pFuelLabel.setTextSize(15f);
        canvas.drawText("F", 33, 41, pFuelLabel);

        // Fuel bar bg
        canvas.drawRoundRect(56, 22, 300, 48, 9, 9, pFuelBarBg);

        // Fuel bar fill
        float fw = (fuel / 100f) * 244f;
        pFuelBar.setColor(fuel > 50 ? Color.GREEN : fuel > 25 ? Color.YELLOW : Color.RED);
        if (fw > 0) canvas.drawRoundRect(56, 22, 56 + fw, 48, 9, 9, pFuelBar);

        pText.setTextSize(13f);
        pText.setColor(Color.WHITE);
        canvas.drawText("FUEL", 303, 40, pText);

        // Coin icon
        pCoin.setColor(Color.rgb(255, 215, 0));
        canvas.drawCircle(30, 74, 14, pCoin);
        pText.setTextSize(26f);
        canvas.drawText(String.valueOf(coins), 54, 86, pText);

        // Diamond icon
        Path dPath = new Path();
        dPath.moveTo(170, 62); dPath.lineTo(182, 74);
        dPath.lineTo(170, 86); dPath.lineTo(158, 74);
        dPath.close();
        canvas.drawPath(dPath, pDiamond);
        canvas.drawText(String.valueOf(diamonds), 194, 86, pText);

        // Distance
        pText.setTextSize(19f);
        canvas.drawText(String.format("%.0fm", distanceM), 250, 86, pText);

        // Score top-centre
        pTextBold.setTextSize(30f);
        pTextBold.setColor(Color.WHITE);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("SCORE  " + score, screenW / 2f, 42, pTextBold);

        // Best
        pTextSmall.setTextSize(22f);
        pTextSmall.setColor(Color.YELLOW);
        pTextSmall.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("BEST  " + highScore, screenW / 2f, 70, pTextSmall);

        // Pause button
        canvas.drawRoundRect(screenW - 78, 10, screenW - 10, 68, 12, 12, pHudBg);
        pGaugeNeedle.setColor(Color.WHITE);
        pGaugeNeedle.setStrokeWidth(8f);
        canvas.drawLine(screenW - 58, 24, screenW - 58, 54, pGaugeNeedle);
        canvas.drawLine(screenW - 38, 24, screenW - 38, 54, pGaugeNeedle);
        pGaugeNeedle.setStrokeWidth(3f);

        // Gauges
        float gaugeY = screenH - 88;
        drawGauge(canvas, (float) screenW / 2 - 80, gaugeY, rpm,   "RPM",   Color.rgb(255, 80, 50));
        drawGauge(canvas, (float) screenW / 2 + 80, gaugeY, boost, "BOOST", Color.CYAN);
    }

    private void drawGauge(Canvas canvas, float cx, float cy, float value, String label, int color) {
        float r = 52f;
        canvas.drawCircle(cx, cy, r, pGaugeBg);

        RectF arc = new RectF(cx - r + 9, cy - r + 9, cx + r - 9, cy + r - 9);
        canvas.drawArc(arc, 150, 240, false, pGaugeTrack);

        pGaugeVal.setColor(color);
        canvas.drawArc(arc, 150, (value / 100f) * 240f, false, pGaugeVal);

        float ang = (float) Math.toRadians(150 + (value / 100f) * 240);
        float nl  = r - 13;
        canvas.drawLine(cx, cy,
                cx + (float) Math.cos(ang) * nl,
                cy + (float) Math.sin(ang) * nl,
                pGaugeNeedle);
        canvas.drawCircle(cx, cy, 5, pGaugeDot);

        pGaugeLabel.setTextSize(15f);
        canvas.drawText(label, cx, cy + r - 6, pGaugeLabel);
    }

    // ─── Controls ─────────────────────────────────────────────────────────────
    private void drawControls(Canvas canvas) {
        // Brake
        pBrkBtn.setColor(brakeDown
                ? Color.argb(235, 220, 55, 55)
                : Color.argb(185, 160, 30, 30));
        canvas.drawRoundRect(brakeRect, 20, 20, pBrkBtn);

        // Gas
        pGasBtn.setColor(gasDown
                ? Color.argb(235, 55, 210, 55)
                : Color.argb(185, 30, 150, 30));
        canvas.drawRoundRect(gasRect, 20, 20, pGasBtn);

        float bScale = screenH / 900f;
        pBtnText.setTextSize(34 * bScale);
        canvas.drawText("◀  BRAKE", brakeRect.centerX(), brakeRect.centerY() + 12 * bScale, pBtnText);
        canvas.drawText("GAS  ▶",   gasRect.centerX(),   gasRect.centerY()   + 12 * bScale, pBtnText);
    }

    // ─── Game Over ────────────────────────────────────────────────────────────
    private void drawGameOver(Canvas canvas) {
        canvas.drawRect(0, 0, screenW, screenH, pOverlay);

        float bx  = screenW / 2f;
        float bl  = bx - 260;
        float br  = bx + 260;
        float bt  = screenH / 2f - 210;
        float bb  = screenH / 2f + 210;
        canvas.drawRoundRect(bl, bt, br, bb, 26, 26, pGoBg);
        canvas.drawRoundRect(bl, bt, br, bb, 26, 26, pGoBorder);

        pGoTitle.setTextSize(58f);
        canvas.drawText("GAME OVER", bx, bt + 68, pGoTitle);

        pGoReason.setTextSize(27f);
        canvas.drawText(flipped ? "Vehicle Flipped!" : "Out of Fuel!", bx, bt + 108, pGoReason);

        pGoStat.setTextSize(28f);
        float ly = bt + 152;
        canvas.drawText("Distance:  " + String.format("%.0f", distanceM) + " m", bx, ly,      pGoStat);
        canvas.drawText("Coins:     " + coins,      bx, ly + 38,  pGoStat);
        canvas.drawText("Diamonds:  " + diamonds,   bx, ly + 76,  pGoStat);
        canvas.drawText("Score:     " + score,       bx, ly + 114, pGoStat);

        pGoScore.setTextSize(27f);
        String hsLine = score >= highScore
                ? "★  NEW BEST: " + score + "  ★"
                : "Best:  " + highScore;
        canvas.drawText(hsLine, bx, ly + 154, pGoScore);

        // Restart button
        float rbL = bx - 160, rbR = bx + 160;
        float rbT = bb - 82,  rbB = bb - 18;
        canvas.drawRoundRect(rbL, rbT, rbR, rbB, 16, 16, pRestartBg);
        pRestartText.setTextSize(36f);
        canvas.drawText("RESTART", bx, rbT + 45, pRestartText);
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  Touch
    // ═════════════════════════════════════════════════════════════════════════
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action      = event.getActionMasked();
        int pIdx        = event.getActionIndex();
        int pId         = event.getPointerId(pIdx);
        float px        = event.getX(pIdx);
        float py        = event.getY(pIdx);

        if (gameState == STATE_GAME_OVER) {
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                float bx = screenW / 2f;
                float bb = screenH / 2f + 210;
                float rbL = bx - 160, rbR = bx + 160;
                float rbT = bb - 82,  rbB = bb - 18;
                if (px >= rbL && px <= rbR && py >= rbT && py <= rbB) {
                    initGame();
                }
            }
            return true;
        }

        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (gasRect != null && gasRect.contains(px, py)) {
                    gasDown  = true; gasPtrId = pId;
                } else if (brakeRect != null && brakeRect.contains(px, py)) {
                    brakeDown = true; brkPtrId = pId;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (pId == gasPtrId)  { gasDown  = false; gasPtrId = -1; }
                if (pId == brkPtrId)  { brakeDown = false; brkPtrId = -1; }
                break;
            case MotionEvent.ACTION_CANCEL:
                gasDown = brakeDown = false;
                gasPtrId = brkPtrId = -1;
                break;
        }
        return true;
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  SurfaceHolder callbacks
    // ═════════════════════════════════════════════════════════════════════════
    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        running = true;
        gameThread = new Thread(this, "GameThread");
        gameThread.start();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        screenW   = width;
        screenH   = height;
        sizeReady = true;
        initGame();
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        running = false;
        try {
            if (gameThread != null) gameThread.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ─── External pause/resume ────────────────────────────────────────────────
    public void pause()  { paused = true;  }
    public void resume() { paused = false; lastTimeMs = System.currentTimeMillis(); }

    // ═════════════════════════════════════════════════════════════════════════
    //  Helpers
    // ═════════════════════════════════════════════════════════════════════════
    private float clamp(float v, float lo, float hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  Collectible
    // ═════════════════════════════════════════════════════════════════════════
    static class Collectible {
        static final int COIN    = 0;
        static final int DIAMOND = 1;
        static final int FUEL    = 2;

        float wx, wy;
        int   type, value;
        float radius = 26f;
        boolean collected = false;

        Collectible(float wx, float wy, int type, int value) {
            this.wx = wx; this.wy = wy;
            this.type = type; this.value = value;
        }
    }
}
