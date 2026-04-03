package com.example.cargame;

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
    private static final float CAR_HALF_WIDTH  = 60f;
    private static final float BODY_HEIGHT_OFF = 55f;
    private static final float FLIP_THRESHOLD  = 2.1f;

    // ─── Terrain ──────────────────────────────────────────────────────────────
    private static final int SEG_WIDTH      = 50;
    private static final int INITIAL_SEGS   = 300;
    private static final int EXTEND_CHUNK   = 120;
    private static final int MAX_SEGS       = 12000;

    // ─── Screen ───────────────────────────────────────────────────────────────
    private int screenW, screenH;
    private boolean sizeReady = false;

    // ─── Threading ────────────────────────────────────────────────────────────
    private final SurfaceHolder surfHolder;
    private Thread   gameThread;
    private volatile boolean running = false;
    private volatile boolean paused  = false;

    // ─── Game State ───────────────────────────────────────────────────────────
    private int gameState = STATE_PLAYING;

    // ─── Vehicle ──────────────────────────────────────────────────────────────
    private float carX, carY;
    private float carVX    = 0;
    private float carAngle = 0;
    private float wheelRot = 0;
    private boolean flipped = false;

    // ─── Camera ───────────────────────────────────────────────────────────────
    private float camX = 0;

    // ─── Controls ─────────────────────────────────────────────────────────────
    private boolean gasDown   = false;
    private boolean brakeDown = false;
    private int     gasPtrId  = -1;
    private int     brkPtrId  = -1;
    private RectF   gasRect, brakeRect;

    // ─── Stats ────────────────────────────────────────────────────────────────
    private float fuel      = 100f;
    private int   coins     = 0;
    private int   diamonds  = 0;
    private float distanceM = 0f;
    private int   score     = 0;
    private int   highScore = 0;
    private float rpm   = 0f;
    private float boost = 0f;

    // ─── Terrain Arrays ───────────────────────────────────────────────────────
    private final float[] txArr = new float[MAX_SEGS];
    private final float[] tyArr = new float[MAX_SEGS];
    private int tSize = 0;

    // ─── Collectibles ─────────────────────────────────────────────────────────
    private final ArrayList<Collectible> items = new ArrayList<>();

    // ─── Clouds ───────────────────────────────────────────────────────────────
    private static final int NUM_CLOUDS = 10;
    private final float[] clX = new float[NUM_CLOUDS];
    private final float[] clY = new float[NUM_CLOUDS];
    private final float[] clW = new float[NUM_CLOUDS];
    private final float[] clH = new float[NUM_CLOUDS];

    // ─── Paints ───────────────────────────────────────────────────────────────
    private Paint pGround, pGrass, pGrassBlade;
    private Paint pCarBody, pCarRoof, pCarWindow, pCarLight, pRearLight;
    private Paint pHead, pHelmet;
    private Paint pWheel, pWheelRim, pWheelSpoke, pWheelHub;
    private Paint pGasBtn, pBrkBtn, pBtnText;
    private Paint pGaugeBg, pGaugeTrack, pGaugeVal, pGaugeNeedle, pGaugeDot, pGaugeLabel;
    private Paint pHudBg, pFuelBarBg, pFuelBar;
    private Paint pText, pTextBold, pTextYellow;
    private Paint pCoin, pCoinOutline, pCoinVal;
    private Paint pDiamond, pDiamShine;
    private Paint pFuelCan, pFuelCanStroke, pFuelLabel;
    private Paint pCloud;
    private Paint pOverlay, pGoBg, pGoBorder, pGoTitle, pGoReason, pGoStat, pGoScore;
    private Paint pRestartBg, pRestartText;
    private Paint pSkyGrad;

    // ─── Misc ─────────────────────────────────────────────────────────────────
    private final Random rng = new Random();
    private SharedPreferences prefs;
    private long lastTimeMs = 0;

    // ═════════════════════════════════════════════════════════════════════════
    public GameView(Context context) {
        super(context);
        surfHolder = getHolder();
        surfHolder.addCallback(this);
        prefs = context.getSharedPreferences("HillClimb", Context.MODE_PRIVATE);
        highScore = prefs.getInt("highScore", 0);
        buildPaints();
        setFocusable(true);
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  Paint construction
    // ═════════════════════════════════════════════════════════════════════════
    private void buildPaints() {
        pGround = fill(Color.rgb(118, 72, 25));
        pGround.setAntiAlias(true);

        pGrass = new Paint();
        pGrass.setColor(Color.rgb(48, 158, 48));
        pGrass.setStyle(Paint.Style.STROKE);
        pGrass.setStrokeWidth(5f);
        pGrass.setAntiAlias(true);

        pGrassBlade = new Paint();
        pGrassBlade.setColor(Color.rgb(28, 128, 28));
        pGrassBlade.setStyle(Paint.Style.STROKE);
        pGrassBlade.setStrokeWidth(2f);
        pGrassBlade.setAntiAlias(true);

        pCarBody = fill(Color.rgb(210, 38, 38)); pCarBody.setAntiAlias(true);
        pCarRoof = fill(Color.rgb(165, 22, 22)); pCarRoof.setAntiAlias(true);
        pCarWindow = fill(Color.rgb(138, 208, 255)); pCarWindow.setAntiAlias(true);
        pCarLight = fill(Color.YELLOW); pCarLight.setAntiAlias(true);
        pRearLight = fill(Color.rgb(255, 55, 55)); pRearLight.setAntiAlias(true);
        pHead = fill(Color.rgb(255, 218, 172)); pHead.setAntiAlias(true);
        pHelmet = fill(Color.rgb(255, 88, 0)); pHelmet.setAntiAlias(true);

        pWheel = fill(Color.rgb(22, 22, 22)); pWheel.setAntiAlias(true);
        pWheelRim = fill(Color.LTGRAY); pWheelRim.setAntiAlias(true);
        pWheelSpoke = new Paint();
        pWheelSpoke.setColor(Color.GRAY);
        pWheelSpoke.setStyle(Paint.Style.STROKE);
        pWheelSpoke.setStrokeWidth(3f);
        pWheelSpoke.setAntiAlias(true);
        pWheelHub = fill(Color.DKGRAY); pWheelHub.setAntiAlias(true);

        pGasBtn = fill(Color.argb(195, 30, 155, 30)); pGasBtn.setAntiAlias(true);
        pBrkBtn = fill(Color.argb(195, 155, 30, 30)); pBrkBtn.setAntiAlias(true);
        pBtnText = new Paint();
        pBtnText.setColor(Color.WHITE);
        pBtnText.setTextAlign(Paint.Align.CENTER);
        pBtnText.setFakeBoldText(true);
        pBtnText.setAntiAlias(true);

        pGaugeBg = fill(Color.argb(190, 18, 18, 18)); pGaugeBg.setAntiAlias(true);
        pGaugeTrack = stroke(Color.rgb(55, 55, 55), 9f);
        pGaugeVal = new Paint();
        pGaugeVal.setStyle(Paint.Style.STROKE);
        pGaugeVal.setStrokeWidth(9f);
        pGaugeVal.setAntiAlias(true);
        pGaugeNeedle = stroke(Color.WHITE, 3f);
        pGaugeNeedle.setStrokeCap(Paint.Cap.ROUND);
        pGaugeDot = fill(Color.WHITE); pGaugeDot.setAntiAlias(true);
        pGaugeLabel = new Paint();
        pGaugeLabel.setColor(Color.LTGRAY);
        pGaugeLabel.setTextAlign(Paint.Align.CENTER);
        pGaugeLabel.setAntiAlias(true);

        pHudBg = fill(Color.argb(158, 0, 0, 0)); pHudBg.setAntiAlias(true);
        pFuelBarBg = fill(Color.rgb(48, 48, 48)); pFuelBarBg.setAntiAlias(true);
        pFuelBar = fill(Color.GREEN); pFuelBar.setAntiAlias(true);

        pText = new Paint(); pText.setColor(Color.WHITE); pText.setAntiAlias(true);
        pTextBold = new Paint(); pTextBold.setColor(Color.WHITE);
        pTextBold.setFakeBoldText(true); pTextBold.setAntiAlias(true);
        pTextYellow = new Paint(); pTextYellow.setColor(Color.YELLOW); pTextYellow.setAntiAlias(true);

        pCoin = fill(Color.rgb(255, 215, 0)); pCoin.setAntiAlias(true);
        pCoinOutline = stroke(Color.rgb(178, 138, 0), 2.5f);
        pCoinVal = new Paint();
        pCoinVal.setColor(Color.WHITE);
        pCoinVal.setTextAlign(Paint.Align.CENTER);
        pCoinVal.setFakeBoldText(true);
        pCoinVal.setAntiAlias(true);

        pDiamond = fill(Color.rgb(78, 168, 255)); pDiamond.setAntiAlias(true);
        pDiamShine = fill(Color.argb(155, 198, 238, 255)); pDiamShine.setAntiAlias(true);

        pFuelCan = fill(Color.rgb(198, 28, 28)); pFuelCan.setAntiAlias(true);
        pFuelCanStroke = stroke(Color.rgb(138, 14, 14), 3.5f);
        pFuelLabel = new Paint();
        pFuelLabel.setColor(Color.WHITE);
        pFuelLabel.setTextAlign(Paint.Align.CENTER);
        pFuelLabel.setFakeBoldText(true);
        pFuelLabel.setAntiAlias(true);

        pCloud = fill(Color.argb(228, 255, 255, 255)); pCloud.setAntiAlias(true);

        pOverlay = fill(Color.argb(172, 0, 0, 0));
        pGoBg = fill(Color.rgb(20, 20, 38)); pGoBg.setAntiAlias(true);
        pGoBorder = stroke(Color.rgb(198, 152, 38), 3f);
        pGoTitle = new Paint();
        pGoTitle.setColor(Color.rgb(255, 58, 58));
        pGoTitle.setFakeBoldText(true);
        pGoTitle.setTextAlign(Paint.Align.CENTER);
        pGoTitle.setAntiAlias(true);
        pGoReason = new Paint();
        pGoReason.setColor(Color.LTGRAY);
        pGoReason.setTextAlign(Paint.Align.CENTER);
        pGoReason.setAntiAlias(true);
        pGoStat = new Paint();
        pGoStat.setColor(Color.WHITE);
        pGoStat.setTextAlign(Paint.Align.CENTER);
        pGoStat.setAntiAlias(true);
        pGoScore = new Paint();
        pGoScore.setColor(Color.YELLOW);
        pGoScore.setFakeBoldText(true);
        pGoScore.setTextAlign(Paint.Align.CENTER);
        pGoScore.setAntiAlias(true);
        pRestartBg = fill(Color.rgb(38, 148, 38)); pRestartBg.setAntiAlias(true);
        pRestartText = new Paint();
        pRestartText.setColor(Color.WHITE);
        pRestartText.setFakeBoldText(true);
        pRestartText.setTextAlign(Paint.Align.CENTER);
        pRestartText.setAntiAlias(true);

        pSkyGrad = new Paint(); pSkyGrad.setAntiAlias(true);
    }

    private Paint fill(int color)   { Paint p = new Paint(); p.setColor(color); p.setStyle(Paint.Style.FILL); return p; }
    private Paint stroke(int color, float w) {
        Paint p = new Paint(); p.setColor(color); p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(w); p.setAntiAlias(true); return p;
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  Game Init
    // ═════════════════════════════════════════════════════════════════════════
    private void initGame() {
        buildTerrain();
        carX = txArr[4] + SEG_WIDTH * 0.5f;
        carY = terrainY(carX) - BODY_HEIGHT_OFF;
        carVX = 0; carAngle = 0; wheelRot = 0; flipped = false;
        fuel = 100f; coins = 0; diamonds = 0; distanceM = 0f;
        score = 0; rpm = 0f; boost = 0f;
        camX = carX - screenW * 0.32f;
        items.clear();
        spawnCollectibles(5, tSize - 4);
        spawnClouds();

        float bH = screenH * 0.22f, bW = screenW * 0.20f;
        float bY = screenH - bH - 14;
        brakeRect = new RectF(16, bY, 16 + bW, bY + bH);
        gasRect   = new RectF(screenW - 16 - bW, bY, screenW - 16, bY + bH);

        gameState = STATE_PLAYING;
        lastTimeMs = System.currentTimeMillis();
    }

    private void spawnClouds() {
        for (int i = 0; i < NUM_CLOUDS; i++) {
            clX[i] = rng.nextFloat() * screenW * 2;
            clY[i] = 40 + rng.nextFloat() * 160;
            clW[i] = 70 + rng.nextFloat() * 80;
            clH[i] = 30 + rng.nextFloat() * 30;
        }
    }

    private void buildTerrain() {
        tSize = INITIAL_SEGS;
        float curY = screenH * 0.75f;
        txArr[0] = 0; tyArr[0] = curY;
        for (int i = 1; i < tSize; i++) {
            txArr[i] = i * SEG_WIDTH;
            float dy = (rng.nextFloat() - 0.45f) * 45f;
            curY = clamp(curY + dy, screenH * 0.3f, screenH * 0.95f);
            tyArr[i] = curY;
        }
    }

    private void extendTerrain() {
        if (tSize + EXTEND_CHUNK >= MAX_SEGS) return;
        float curY = tyArr[tSize - 1];
        for (int i = 0; i < EXTEND_CHUNK; i++) {
            int idx = tSize + i;
            txArr[idx] = idx * SEG_WIDTH;
            float dy = (rng.nextFloat() - 0.45f) * 45f;
            curY = clamp(curY + dy, screenH * 0.3f, screenH * 0.95f);
            tyArr[idx] = curY;
        }
        spawnCollectibles(tSize, tSize + EXTEND_CHUNK - 1);
        tSize += EXTEND_CHUNK;
    }

    private void spawnCollectibles(int si, int ei) {
        for (int i = si + 10; i < ei; i += 15 + rng.nextInt(15)) {
            float wx = i * SEG_WIDTH;
            float wy = terrainY(wx) - 45f;
            int r = rng.nextInt(100);
            if (r < 70)      items.add(new Collectible(wx, wy, Collectible.COIN, 5 + rng.nextInt(3) * 5));
            else if (r < 85) items.add(new Collectible(wx, wy, Collectible.FUEL, 0));
            else             items.add(new Collectible(wx, wy, Collectible.DIAMOND, 0));
        }
    }

    // ─── Terrain Utils ────────────────────────────────────────────────────────
    private float terrainY(float x) {
        int i = (int)(x / SEG_WIDTH);
        if (i < 0) return tyArr[0];
        if (i >= tSize - 1) return tyArr[tSize - 1];
        float t = (x % SEG_WIDTH) / SEG_WIDTH;
        return tyArr[i] * (1 - t) + tyArr[i + 1] * t;
    }

    private float terrainAngle(float x) {
        int i = (int)(x / SEG_WIDTH);
        if (i < 0) i = 0; if (i >= tSize - 1) i = tSize - 2;
        return (float) Math.atan2(tyArr[i + 1] - tyArr[i], SEG_WIDTH);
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
            long now   = System.currentTimeMillis();
            float dtMs = Math.min(now - lastTimeMs, 50f);
            lastTimeMs = now;
            float dt   = dtMs / 16.67f;

            update(dt);

            Canvas canvas = surfHolder.lockCanvas();
            if (canvas != null) {
                draw(canvas);
                surfHolder.unlockCanvasAndPost(canvas);
            }

            long elapsed = System.currentTimeMillis() - now;
            long sleep   = 16L - elapsed;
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

        float slope    = terrainAngle(carX);
        float slopeSin = (float) Math.sin(slope);
        float slopeCos = (float) Math.cos(slope);

        // Engine
        if (gasDown && fuel > 0) {
            carVX += ENGINE_POWER * slopeCos * dt;
            fuel  -= FUEL_BURN_RATE * dt;
            rpm = clamp(rpm + 4f * dt, 0, 100);
            boost = clamp(boost + 2.5f * dt, 0, 100);
        } else {
            rpm   = clamp(rpm - 3f * dt, 0, 100);
            boost = clamp(boost - 2f * dt, 0, 100);
        }

        // Brakes
        if (brakeDown) {
            if (carVX > 0) carVX = Math.max(0, carVX - BRAKE_POWER * dt);
            else           carVX = Math.min(0, carVX + BRAKE_POWER * dt);
        }

        // Physics
        carVX *= Math.pow(FRICTION, dt);
        carVX = clamp(carVX, -MAX_SPEED * 0.5f, MAX_SPEED);
        carVX -= slopeSin * GRAVITY * dt;

        carX += carVX * dt;
        carY = terrainY(carX) - BODY_HEIGHT_OFF;
        carAngle = (float) (slope * 0.85);

        wheelRot += carVX * 0.15f * dt;
        distanceM = Math.max(distanceM, carX / 10f);
        score = (int) (distanceM + coins * 10 + diamonds * 50);

        // Flip check
        float roll = Math.abs(carAngle);
        if (roll > FLIP_THRESHOLD) { flipped = true; endGame(); }

        // Fuel check
        if (fuel <= 0) { fuel = 0; if (Math.abs(carVX) < 0.1f) endGame(); }

        // Camera
        float targetCamX = carX - screenW * 0.32f;
        camX += (targetCamX - camX) * 0.15f;

        // Terrain extension
        if (carX > txArr[tSize - 100]) extendTerrain();

        // Collectibles
        Iterator<Collectible> it = items.iterator();
        while (it.hasNext()) {
            Collectible c = it.next();
            if (c.collected) continue;
            float dx = c.wx - carX, dy = c.wy - carY;
            if (dx * dx + dy * dy < (c.radius + 35) * (c.radius + 35)) {
                c.collected = true;
                if (c.type == Collectible.COIN)    coins++;
                else if (c.type == Collectible.DIAMOND) diamonds++;
                else if (c.type == Collectible.FUEL)    fuel = Math.min(100f, fuel + 25f);
            }
            if (c.wx < camX - 200) it.remove();
        }

        if (score > highScore) {
            highScore = score;
            prefs.edit().putInt("highScore", highScore).apply();
        }
    }

    private void endGame() {
        gameState = STATE_GAME_OVER;
        gasDown = brakeDown = false;
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  Draw
    // ═════════════════════════════════════════════════════════════════════════
    @Override
    public void draw(Canvas canvas) {
        super.draw(canvas);
        if (!sizeReady) { canvas.drawColor(Color.BLACK); return; }

        // Sky gradient
        pSkyGrad.setShader(new LinearGradient(0, 0, 0, screenH * 0.65f,
                Color.rgb(55, 135, 255), Color.rgb(158, 218, 255), Shader.TileMode.CLAMP));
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
            float sx = clX[i] - camX, sy = clY[i];
            float w = clW[i], h = clH[i];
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

        // Ground fill
        Path gp = new Path();
        gp.moveTo(txArr[si] - camX, tyArr[si]);
        for (int i = si + 1; i <= ei; i++) gp.lineTo(txArr[i] - camX, tyArr[i]);
        gp.lineTo(txArr[ei] - camX, screenH + 10);
        gp.lineTo(txArr[si] - camX, screenH + 10);
        gp.close();
        canvas.drawPath(gp, pGround);

        // Grass line
        for (int i = si; i < ei; i++) {
            canvas.drawLine(txArr[i] - camX, tyArr[i], txArr[i+1] - camX, tyArr[i+1], pGrass);
        }

        // Grass blades
        for (int i = si; i < ei; i += 2) {
            float wx = txArr[i];
            float ang = terrainAngle(wx);
            float px = -(float) Math.sin(ang);
            float py =  (float) Math.cos(ang);
            float len = 9 + rng.nextFloat() * 4;
            float sx = wx - camX, sy = tyArr[i];
            canvas.drawLine(sx, sy, sx + px * len, sy - py * len, pGrassBlade);
        }
    }

    // ─── Collectibles ─────────────────────────────────────────────────────────
    private void drawItems(Canvas canvas) {
        for (Collectible c : items) {
            if (c.collected) continue;
            float sx = c.wx - camX, sy = c.wy;
            if (sx < -60 || sx > screenW + 60) continue;
            switch (c.type) {
                case Collectible.COIN:    drawCoin(canvas, sx, sy, c.value);    break;
                case Collectible.DIAMOND: drawDiamond(canvas, sx, sy);          break;
                case Collectible.FUEL:    drawFuelCan(canvas, sx, sy);          break;
            }
        }
    }

    private void drawCoin(Canvas canvas, float x, float y, int value) {
        float r = value >= 100 ? 21f : value >= 25 ? 17f : 13f;
        pCoin.setColor(value >= 500 ? Color.rgb(255, 108, 0)
                     : value >= 100 ? Color.rgb(255, 198, 0)
                     :                Color.rgb(255, 215, 0));
        canvas.drawCircle(x, y, r, pCoin);
        canvas.drawCircle(x, y, r, pCoinOutline);
        pCoinVal.setTextSize(r * 0.95f);
        canvas.drawText(value >= 1000 ? "K" : String.valueOf(value), x, y + r * 0.38f, pCoinVal);
    }

    private void drawDiamond(Canvas canvas, float x, float y) {
        Path p = new Path();
        p.moveTo(x, y - 22); p.lineTo(x + 16, y);
        p.lineTo(x, y + 22); p.lineTo(x - 16, y); p.close();
        canvas.drawPath(p, pDiamond);
        Path shine = new Path();
        shine.moveTo(x - 6, y - 20); shine.lineTo(x + 6, y - 11);
        shine.lineTo(x, y - 9); shine.close();
        canvas.drawPath(shine, pDiamShine);
    }

    private void drawFuelCan(Canvas canvas, float x, float y) {
        canvas.drawRoundRect(x - 14, y - 24, x + 14, y + 16, 5, 5, pFuelCan);
        // Handle outline
        pFuelCanStroke.setStyle(Paint.Style.STROKE);
        canvas.drawRoundRect(x - 7, y - 36, x + 7, y - 24, 4, 4, pFuelCanStroke);
        // Spout
        canvas.drawRect(x + 12, y - 30, x + 22, y - 22, pFuelCan);
        pFuelLabel.setTextSize(16f);
        canvas.drawText("F", x, y + 7, pFuelLabel);
    }

    // ─── Car ──────────────────────────────────────────────────────────────────
    private void drawCar(Canvas canvas) {
        float sx   = carX - camX;
        float sy   = carY;
        float cosa = (float) Math.cos(carAngle);
        float sina  = (float) Math.sin(carAngle);

        // Wheel world positions (screen-relative)
        float rsx = sx - cosa * CAR_HALF_WIDTH;
        float rsy = sy - sina  * CAR_HALF_WIDTH + 28f;
        float fsx = sx + cosa * CAR_HALF_WIDTH;
        float fsy = sy + sina  * CAR_HALF_WIDTH + 28f;

        drawWheel(canvas, rsx, rsy); // rear first (behind)

        canvas.save();
        canvas.translate(sx, sy);
        canvas.rotate((float) Math.toDegrees(carAngle));

        // Chassis
        canvas.drawRoundRect(-68, -32, 68, 14, 14, 14, pCarBody);
        // Roof
        Path roof = new Path();
        roof.moveTo(-42, -32); roof.lineTo(-22, -72);
        roof.lineTo( 32, -72); roof.lineTo( 62, -32); roof.close();
        canvas.drawPath(roof, pCarRoof);
        // Window
        Path win = new Path();
        win.moveTo(-30, -32); win.lineTo(-14, -65);
        win.lineTo( 26, -65); win.lineTo( 52, -32); win.close();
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

        drawWheel(canvas, fsx, fsy); // front on top
    }

    private void drawWheel(Canvas canvas, float cx, float cy) {
        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate((float) Math.toDegrees(wheelRot));
        canvas.drawCircle(0, 0, WHEEL_RADIUS, pWheel);
        canvas.drawCircle(0, 0, WHEEL_RADIUS * 0.52f, pWheelRim);
        for (int i = 0; i < 5; i++) {
            float a = (float)(i * Math.PI * 2.0 / 5.0);
            canvas.drawLine(0, 0,
                    (float) Math.cos(a) * WHEEL_RADIUS * 0.48f,
                    (float) Math.sin(a) * WHEEL_RADIUS * 0.48f,
                    pWheelSpoke);
        }
        canvas.drawCircle(0, 0, 6, pWheelHub);
        canvas.restore();
    }

    // ─── HUD ──────────────────────────────────────────────────────────────
    private void drawHUD(Canvas canvas) {
        // Fuel panel background
        canvas.drawRoundRect(10, 10, 340, 116, 14, 14, pHudBg);

        // Fuel canister icon
        canvas.drawRoundRect(18, 20, 48, 50, 5, 5, pFuelCan);
        pFuelLabel.setTextSize(14f);
        canvas.drawText("F", 33, 40, pFuelLabel);

        // Fuel bar background + fill
        canvas.drawRoundRect(56, 23, 302, 49, 9, 9, pFuelBarBg);
        float fw = (fuel / 100f) * 246f;
        pFuelBar.setColor(fuel > 50 ? Color.GREEN : fuel > 25 ? Color.YELLOW : Color.RED);
        if (fw > 0) canvas.drawRoundRect(56, 23, 56 + fw, 49, 9, 9, pFuelBar);
        pText.setTextSize(13f); pText.setColor(Color.WHITE);
        canvas.drawText("FUEL", 307, 41, pText);

        // Coin icon + counter
        pCoin.setColor(Color.rgb(255, 215, 0));
        canvas.drawCircle(30, 75, 14, pCoin);
        pText.setTextSize(26f);
        canvas.drawText(String.valueOf(coins), 54, 88, pText);

        // Diamond icon + counter
        Path dp = new Path();
        dp.moveTo(170, 63); dp.lineTo(182, 75); dp.lineTo(170, 87); dp.lineTo(158, 75); dp.close();
        canvas.drawPath(dp, pDiamond);
        canvas.drawText(String.valueOf(diamonds), 196, 88, pText);

        // Distance
        pText.setTextSize(19f);
        canvas.drawText(String.format("%.0fm", distanceM), 250, 88, pText);

        // Score + best (top-centre)
        pTextBold.setTextSize(30f);
        pTextBold.setColor(Color.WHITE);
        pTextBold.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("SCORE  " + score, screenW / 2f, 42, pTextBold);

        pTextYellow.setTextSize(22f);
        pTextYellow.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("BEST  " + highScore, screenW / 2f, 70, pTextYellow);

        // Pause button (top-right)
        canvas.drawRoundRect(screenW - 78, 10, screenW - 10, 68, 12, 12, pHudBg);
        pGaugeNeedle.setColor(Color.WHITE);
        pGaugeNeedle.setStrokeWidth(8f);
        canvas.drawLine(screenW - 58, 24, screenW - 58, 54, pGaugeNeedle);
        canvas.drawLine(screenW - 38, 24, screenW - 38, 54, pGaugeNeedle);
        pGaugeNeedle.setStrokeWidth(3f);

        // Gauges
        float gy = screenH - 90f;
        drawGauge(canvas, screenW / 2f - 80, gy, rpm,   "RPM",   Color.rgb(255, 75, 45));
        drawGauge(canvas, screenW / 2f + 80, gy, boost, "BOOST", Color.CYAN);
    }

    private void drawGauge(Canvas canvas, float cx, float cy, float value, String label, int color) {
        float r = 52f;
        canvas.drawCircle(cx, cy, r, pGaugeBg);
        RectF arc = new RectF(cx - r + 9, cy - r + 9, cx + r - 9, cy + r - 9);
        canvas.drawArc(arc, 150, 240, false, pGaugeTrack);
        pGaugeVal.setColor(color);
        canvas.drawArc(arc, 150, (value / 100f) * 240f, false, pGaugeVal);
        float ang = (float) Math.toRadians(150 + (value / 100f) * 240);
        float nl  = r - 14;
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
        pBrkBtn.setColor(brakeDown ? Color.argb(235, 218, 52, 52) : Color.argb(185, 152, 28, 28));
        canvas.drawRoundRect(brakeRect, 20, 20, pBrkBtn);

        pGasBtn.setColor(gasDown ? Color.argb(235, 52, 208, 52) : Color.argb(185, 28, 148, 28));
        canvas.drawRoundRect(gasRect, 20, 20, pGasBtn);

        float sc = screenH / 900f;
        pBtnText.setTextSize(34 * sc);
        canvas.drawText("◀  BRAKE", brakeRect.centerX(), brakeRect.centerY() + 12 * sc, pBtnText);
        canvas.drawText("GAS  ▶",   gasRect.centerX(),   gasRect.centerY()   + 12 * sc, pBtnText);
    }

    // ─── Game Over screen ─────────────────────────────────────────────────────
    private void drawGameOver(Canvas canvas) {
        canvas.drawRect(0, 0, screenW, screenH, pOverlay);

        float bx = screenW / 2f;
        float bl = bx - 262, br = bx + 262;
        float bt = screenH / 2f - 212, bb = screenH / 2f + 212;

        canvas.drawRoundRect(bl, bt, br, bb, 26, 26, pGoBg);
        canvas.drawRoundRect(bl, bt, br, bb, 26, 26, pGoBorder);

        pGoTitle.setTextSize(56f);
        canvas.drawText("GAME OVER", bx, bt + 66, pGoTitle);

        pGoReason.setTextSize(26f);
        canvas.drawText(flipped ? "Vehicle Flipped!" : "Out of Fuel!", bx, bt + 106, pGoReason);

        pGoStat.setTextSize(27f);
        float ly = bt + 150;
        canvas.drawText("Distance :  " + String.format("%.0f", distanceM) + " m", bx, ly,       pGoStat);
        canvas.drawText("Coins    :  " + coins,      bx, ly + 38f,  pGoStat);
        canvas.drawText("Diamonds :  " + diamonds,   bx, ly + 76f,  pGoStat);
        canvas.drawText("Score    :  " + score,       bx, ly + 114f, pGoStat);

        pGoScore.setTextSize(26f);
        String hsLine = score >= highScore ? "\u2605  NEW BEST: " + score + "  \u2605" : "Best:  " + highScore;
        canvas.drawText(hsLine, bx, ly + 152f, pGoScore);

        // Restart button
        float rbL = bx - 158, rbR = bx + 158;
        float rbT = bb - 82,  rbB = bb - 18;
        canvas.drawRoundRect(rbL, rbT, rbR, rbB, 16, 16, pRestartBg);
        pRestartText.setTextSize(36f);
        canvas.drawText("RESTART", bx, rbT + 45, pRestartText);
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  Touch handling
    // ═════════════════════════════════════════════════════════════════════════
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        int pIdx   = event.getActionIndex();
        int pId    = event.getPointerId(pIdx);
        float px   = event.getX(pIdx);
        float py   = event.getY(pIdx);

        if (gameState == STATE_GAME_OVER) {
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                float bx = screenW / 2f, bb = screenH / 2f + 212;
                if (px >= bx - 158 && px <= bx + 158 && py >= bb - 82 && py <= bb - 18) {
                    initGame();
                }
            }
            return true;
        }

        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (gasRect   != null && gasRect.contains(px, py))   { gasDown   = true; gasPtrId = pId; }
                if (brakeRect != null && brakeRect.contains(px, py)) { brakeDown = true; brkPtrId = pId; }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (pId == gasPtrId) { gasDown   = false; gasPtrId = -1; }
                if (pId == brkPtrId) { brakeDown = false; brkPtrId = -1; }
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
        running    = true;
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
        try { if (gameThread != null) gameThread.join(2000); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    // ─── Activity lifecycle hooks ─────────────────────────────────────────────
    public void pause()  { paused = true; }
    public void resume() { paused = false; lastTimeMs = System.currentTimeMillis(); }

    // ─── Utility ──────────────────────────────────────────────────────────────
    private float clamp(float v, float lo, float hi) { return v < lo ? lo : Math.min(v, hi); }

    // ═════════════════════════════════════════════════════════════════════════
    //  Inner class – Collectible
    // ═════════════════════════════════════════════════════════════════════════
    static class Collectible {
        static final int COIN    = 0;
        static final int DIAMOND = 1;
        static final int FUEL    = 2;

        float wx, wy;
        int   type, value;
        float radius  = 26f;
        boolean collected = false;

        Collectible(float wx, float wy, int type, int value) {
            this.wx = wx; this.wy = wy; this.type = type; this.value = value;
        }
    }
}
