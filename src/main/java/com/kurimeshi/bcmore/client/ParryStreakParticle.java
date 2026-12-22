package com.kurimeshi.bcmore.client;

import com.kurimeshi.bcmore.bcmoreparticles;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import com.kurimeshi.bcmore.bcmore;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

public class ParryStreakParticle extends SingleQuadParticle {

    // ---- 形(線の本数は burst() の count 引数) ----
    private static final int TRAIL_LENGTH = 140;        // 1本あたりの粒の数
    private static final double TOTAL_LENGTH = 3.0;     // 線の全長
    private static final double SPACING_JITTER = 0.8;   // 間隔のばらつき(0 = 等間隔 / 1 = 隣の粒と重なるくらい)

    // ---- 動き ----
    private static final float START_SIZE = 0.02f;
    private static final float FRICTION = 0.54f;        // 弱めるとフワッと遠くまで広がる
    private static final double MAX_SPEED = 0.50;

    // ---- 寿命(根元は短く先端は長く = 中央から先に消える) ----
    private static final int LIFETIME_ROOT = 12;
    private static final int LIFETIME_TIP = 30;

    // ---- 重力(先端ほど強く、根元ほど弱くして線をしならせる) ----
    private static final float GRAVITY_TIP = 1.2f;      // 先端の粒の重力(大きいほど先端が垂れる)
    private static final float GRAVITY_ROOT = 0.1f;     // 根元の粒の重力(0 = 中央部は落ちない)
    private static final float GRAVITY_RAMP = 0.0f;     // 寿命のこの割合までに重力が全開になる(0 = 最初から全開)

    // ---- 飛ぶ方向 ----
    private static final double FRONT_EXCLUDE_DOT = 0.85;   // 視線の真正面(この内積より正面寄り)には飛ばさない。自分側には飛んでよい
    private static final double COUNT_MIN_RATIO = 0.5;      // 線の本数は count × (この値〜1.0) の間でランダム
    private static final double LINE_SCALE_MIN = 0.6;       // 1本ごとの長さ・速さの倍率(最大は1.0)

    // ---- 色(テクスチャは白前提。色はコードで掛ける) ----
    private static final float[] ORANGE = {1.0f, 0.55f, 0.10f};
    private static final float[] YELLOW = {1.0f, 0.90f, 0.20f};
    private static final float[] WHITE  = {1.0f, 1.00f, 1.00f};
    private static final float[] BLUE       = {0.15f, 0.35f, 1.00f};
    private static final float[] LIGHT_BLUE = {0.45f, 0.90f, 1.00f};
    private static final float[][][] PALETTES = {
            {ORANGE, YELLOW},   // オレンジ → 黄色
            {YELLOW, WHITE},    // 黄色 → 白
            {YELLOW, YELLOW},   // 黄色のみ
            {ORANGE, ORANGE}    // オレンジのみ
    };

    // ---- 火花の色の指定(アイテムタグ。色は完全に自由) ----
    // メインハンドのアイテムが、次の名前のタグに入っていると、その色になる(どれにも入っていなければランダム)。
    //   bettercombatmore:spark_color/RRGGBB          その色だけ        例: spark_color/00ccff (水色)
    //   bettercombatmore:spark_color/RRGGBB_RRGGBB   最初の色 → 最後の色  例: spark_color/00ff55_ffffff (緑 → 白)
    // RRGGBB は 16進数の色(web の #RRGGBB から # を除いたもの。小文字)。タグは自分でデータパックに作る。
    private static final String COLOR_TAG_PREFIX = "spark_color/";

    /** アイテムのタグから、火花の色 {開始色, 終了色} を決める。指定がなければ null(ランダム) */
    public static float[][] colorFor(ItemStack stack) {
        if (stack.isEmpty()) return null;
        String best = null;
        var tags = BuiltInRegistries.ITEM.wrapAsHolder(stack.getItem()).tags().iterator();
        while (tags.hasNext()) {
            var id = tags.next().location();
            if (!id.getNamespace().equals(bcmore.MODID)) continue;
            String path = id.getPath();
            if (!path.startsWith(COLOR_TAG_PREFIX)) continue;
            if (parseColor(path.substring(COLOR_TAG_PREFIX.length())) == null) continue;
            if (best == null || path.compareTo(best) < 0) best = path;   // 複数あるときは名前順で最初のもの
        }
        return best == null ? null : parseColor(best.substring(COLOR_TAG_PREFIX.length()));
    }

    /**
     * 火花の色の候補を決める。1本ごとに、この中からランダムに選ばれる。
     *  1. 色タグ(spark_color/…)があれば、その色だけ
     *  2. エンチャントされていれば、青・水色
     *  3. どちらでもなければ null(通常の色のランダム)
     */
    public static float[][][] paletteFor(ItemStack stack) {
        if (stack.isEmpty()) return null;
        float[][] tagged = colorFor(stack);
        if (tagged != null) return new float[][][]{tagged};
        if (stack.isEnchanted()) return ENCHANTED_PALETTES;
        return null;
    }

    /** "rrggbb" または "rrggbb_rrggbb" を {開始色, 終了色}(各 r,g,b が 0〜1)にする。形式が違えば null */
    private static float[][] parseColor(String text) {
        String[] parts = text.split("_");
        if (parts.length < 1 || parts.length > 2) return null;
        float[] from = hexToRgb(parts[0]);
        float[] to = parts.length == 2 ? hexToRgb(parts[1]) : from;
        return (from == null || to == null) ? null : new float[][]{from, to};
    }

    private static float[] hexToRgb(String hex) {
        if (hex.length() != 6) return null;
        try {
            int rgb = Integer.parseInt(hex, 16);
            return new float[]{((rgb >> 16) & 0xFF) / 255f, ((rgb >> 8) & 0xFF) / 255f, (rgb & 0xFF) / 255f};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // エンチャントされたアイテムを持っているときの色(青 / 水色)。色タグの指定がなければこちらが使われる
    private static final float[][][] ENCHANTED_PALETTES = {
            {BLUE, LIGHT_BLUE},         // 青 → 水色
            {LIGHT_BLUE, LIGHT_BLUE},   // 水色のみ
            {BLUE, BLUE}                // 青のみ
    };

    // burst() が「この線の設定」を渡すための一時置き場(addParticle は同期でコンストラクタを呼ぶ)
    private static float[][] pendingPalette = null;   // この線の色 {開始色, 終了色}。null ならランダム
    private static float pendingGravityScale = 1.0f;   // この線の重力倍率

    private final float baseGravity;
    private final float[] colorFrom;
    private final float[] colorTo;

    protected ParryStreakParticle(ClientLevel level, double x, double y, double z,
                                  double dx, double dy, double dz, SpriteSet sprites) {
        super(level, x, y, z, sprites.first());
        this.hasPhysics = true;          // 壁・床・天井に当たる
        this.setSize(0.02f, 0.02f);      // 当たり判定を小さくして、壁ぎりぎりまで進めるように
        this.friction = FRICTION;
        this.xd = dx;
        this.yd = dy;
        this.zd = dz;

        // 初速の大きさ = 先端度合い(burst側で speed = MAX_SPEED * ratio * lineScale にしている)
        double speed = Math.sqrt(dx * dx + dy * dy + dz * dz);
        float tip = (float) Mth.clamp(speed / MAX_SPEED, 0.0, 1.0);

        // 根元ほど早く消え、先端ほど長く残る
        this.lifetime = Math.round(Mth.lerp(tip, LIFETIME_ROOT, LIFETIME_TIP));

        this.baseGravity = Mth.lerp(tip * tip, GRAVITY_ROOT, GRAVITY_TIP) * pendingGravityScale;
        this.gravity = baseGravity;

        float[][] pal = pendingPalette != null ? pendingPalette : PALETTES[this.random.nextInt(PALETTES.length)];
        this.colorFrom = pal[0];
        this.colorTo = pal[1];
        this.setColor(colorFrom[0], colorFrom[1], colorFrom[2]);
    }

    @Override
    public float getQuadSize(float partialTicks) {
        float p = (this.age + partialTicks) / this.lifetime;
        return START_SIZE * (1.0f - p);
    }

    @Override
    public void tick() {
        this.xo = this.x;
        this.yo = this.y;
        this.zo = this.z;

        if (this.age++ >= this.lifetime) {
            this.remove();
            return;
        }

        // 重力(GRAVITY_RAMP が 0 なら最初から全開。0除算を避ける)
        float ramp = GRAVITY_RAMP <= 0.0f
                ? 1.0f
                : Mth.clamp(this.age / (this.lifetime * GRAVITY_RAMP), 0f, 1f);
        this.gravity = baseGravity * ramp;
        this.yd -= 0.04 * this.gravity;

        // 移動(hasPhysics = true なのでブロックと衝突する)
        double wantX = this.xd;
        double wantY = this.yd;
        double wantZ = this.zd;
        double beforeY = this.y;
        this.move(wantX, wantY, wantZ);

        if (this.onGround) {
            // 床に着いたら完全に止まる
            this.xd = 0;
            this.yd = 0;
            this.zd = 0;
        } else {
            // 壁に当たったら横方向を止める(あとは重力で壁沿いに落ちる)
            if ((wantX != 0 && this.xd == 0) || (wantZ != 0 && this.zd == 0)) {
                this.xd = 0;
                this.zd = 0;
            }
            // 天井に当たったら上向きの動きを止める
            if (wantY > 0 && (this.y - beforeY) < wantY - 1.0e-7) {
                this.yd = 0;
            }
            // 摩擦(空気抵抗)
            this.xd *= this.friction;
            this.yd *= this.friction;
            this.zd *= this.friction;
        }

        // 時間とともに色を変える
        float p = Mth.clamp(this.age / (float) this.lifetime, 0f, 1f);
        this.setColor(
                Mth.lerp(p, colorFrom[0], colorTo[0]),
                Mth.lerp(p, colorFrom[1], colorTo[1]),
                Mth.lerp(p, colorFrom[2], colorTo[2]));
        this.setAlpha(1.0f);
    }

    @Override
    protected SingleQuadParticle.Layer getLayer() {
        return SingleQuadParticle.Layer.bySprite(this.sprite);
    }

    protected int getLightColor(float partialTick) {
        return 0xF000F0;
    }

    /** 視線 facing の真正面(円錐)を除いた、ランダムな方向を1つ選ぶ。自分側にも飛ぶ */
    private static Vec3 randomDirection(RandomSource rnd, Vec3 facing) {
        for (int k = 0; k < 32; k++) {
            double x = rnd.nextDouble() * 2.0 - 1.0;
            double y = rnd.nextDouble() * 2.0 - 1.0;
            double z = rnd.nextDouble() * 2.0 - 1.0;
            double len2 = x * x + y * y + z * z;
            if (len2 < 1.0e-4 || len2 > 1.0) continue;     // 球の外・中心すぎは捨てる(偏り防止)
            Vec3 d = new Vec3(x, y, z).normalize();
            if (d.dot(facing) <= FRONT_EXCLUDE_DOT) return d;
        }
        return facing.scale(-1.0);   // 見つからなかったときは真後ろ
    }

    /** 呼び出し側を変えなくていいように、向きは自分の視線を使う */
    public static void burst(ClientLevel level, Vec3 pos, int count) {
        net.minecraft.client.player.LocalPlayer self = net.minecraft.client.Minecraft.getInstance().player;
        Vec3 facing = self != null ? self.getLookAngle() : new Vec3(0, 0, 1);
        float[][][] palette = self != null ? paletteFor(self.getMainHandItem()) : null;
        burst(level, pos, count, facing, palette);
    }

    /** pos から、本数・方向・長さをランダムにして放射する(facing の真正面だけは避ける) */
    public static void burst(ClientLevel level, Vec3 pos, int count, Vec3 facing) {
        burst(level, pos, count, facing, null);
    }

    /** palettePool({開始色, 終了色} の候補)があればその中から1本ごとにランダム、null なら通常の色のランダム */
    public static void burst(ClientLevel level, Vec3 pos, int count, Vec3 facing, float[][][] palettePool) {
        RandomSource rnd = level.getRandom();
        facing = facing.normalize();

        int min = Math.max(3, (int) Math.round(count * COUNT_MIN_RATIO));
        int lines = min + rnd.nextInt(Math.max(1, count - min + 1));

        try {
            for (int i = 0; i < lines; i++) {
                Vec3 dir = randomDirection(rnd, facing);

                float[][][] pool = palettePool != null ? palettePool : PALETTES;
                pendingPalette = pool[rnd.nextInt(pool.length)];         // この1本の色を決める
                pendingGravityScale = 0.6f + rnd.nextFloat() * 0.8f;     // この1本の重力倍率(0.6〜1.4倍)
                double lineScale = LINE_SCALE_MIN + rnd.nextDouble() * (1.0 - LINE_SCALE_MIN);   // この1本の長さ・速さ

                for (int j = 0; j < TRAIL_LENGTH; j++) {
                    // 粒どうしの間隔を少しランダムにする(全体の長さは変えない)
                    double jitter = (rnd.nextDouble() - 0.5) * SPACING_JITTER;
                    double ratio = Mth.clamp((j + jitter) / (TRAIL_LENGTH - 1), 0.0, 1.0);

                    double offset = ratio * TOTAL_LENGTH * lineScale;
                    double px = pos.x + dir.x * offset;
                    double py = pos.y + dir.y * offset;
                    double pz = pos.z + dir.z * offset;

                    double speed = MAX_SPEED * ratio * lineScale;

                    level.addParticle(bcmoreparticles.PARRY_STREAK.get(),
                            px, py, pz,
                            dir.x * speed, dir.y * speed, dir.z * speed);
                }
            }
        } finally {
            pendingPalette = null;
            pendingGravityScale = 1.0f;
        }
    }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;
        public Provider(SpriteSet sprites) { this.sprites = sprites; }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level,
                                       double x, double y, double z,
                                       double dx, double dy, double dz,
                                       RandomSource random) {
            return new ParryStreakParticle(level, x, y, z, dx, dy, dz, sprites);
        }
    }
}