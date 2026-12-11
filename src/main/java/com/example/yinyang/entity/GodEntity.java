package com.example.yinyang.entity;

import com.example.yinyang.YinYangMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.goal.MoveTowardsTargetGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;
import virtuoel.pehkui.api.ScaleTypes;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * GOD. Above every other boss in this mod: it erases every living thing in a 96-block radius,
 * and every few seconds it purges every loaded entity in the dimension (Ein Sof), including
 * Yogiri Takatou and God Of Yinyang. Players near it are shielded from other damage.
 * Nothing it does depends on health.
 */
public class GodEntity extends Monster implements GeoEntity {

    private static final float SCALE = 8.0F;
    private static final double AURA_RANGE = 96.0D;
    private static final double PUNCH_RANGE = 8.0D;
    private static final int PUNCH_COOLDOWN = 6;
    private static final double TELEPORT_LIMIT = 30_000_000.0D;
    private static final double VOID_LIMIT = -100.0D;
    private static final int INTRO_TICKS = 200;
    private static final double INTRO_RANGE = 160.0D;
    private static final int JUDGEMENT_INTERVAL = 300;
    private static final int JUDGEMENT_CHARGE = 100;
    private static final int PURGE_PER_TICK = 150;
    private static final List<Anchor> ANCHORS = new CopyOnWriteArrayList<>();

    private final ServerBossEvent bossEvent = new ServerBossEvent(
            Component.literal("GOD - Absolute Infinity"),
            BossEvent.BossBarColor.WHITE,
            BossEvent.BossBarOverlay.PROGRESS);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final Level spawnLevel;
    private final List<Entity> judgementQueue = new ArrayList<>();
    private final Set<UUID> reported = new HashSet<>();
    private boolean introDone = false;
    private int introTicks = 0;
    private Marker cameraMarker;
    private Anchor anchor;
    private int judgementCooldown = 200;
    private int judgementCharge = -1;
    private int punchCooldown = 0;

    public GodEntity(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.spawnLevel = level;
        this.moveControl = new FlyingMoveControl(this, 10, true);
        this.navigation = new FlyingPathNavigation(this, level);
        this.xpReward = 0;
        ScaleTypes.BASE.getScaleData(this).setScale(SCALE);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 4096.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.5D)
                .add(Attributes.FLYING_SPEED, 0.6D)
                .add(Attributes.FOLLOW_RANGE, 128.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(1, new MoveTowardsTargetGoal(this, 1.0D, 128.0F));
        this.goalSelector.addGoal(2, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, LivingEntity.class, true,
                target -> target.isAlive() && !(target instanceof GodEntity)));
    }

    // ---------------------------------------------------------------
    // Peaceful mode and despawning never touch it
    // ---------------------------------------------------------------

    public boolean shouldDespawnInPeaceful() {
        return false;
    }

    @Override
    public void checkDespawn() {
        // never despawns
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    // ---------------------------------------------------------------
    // Save data
    // ---------------------------------------------------------------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("IntroDone", this.introDone);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.introDone = tag.getBoolean("IntroDone");
    }

    // ---------------------------------------------------------------
    // Invulnerability
    // ---------------------------------------------------------------

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return true;
    }

    public boolean canBeAffected(MobEffectInstance effect) {
        return false;
    }

    @Override
    public void die(DamageSource source) {
        System.out.println("[GOD] death refused");
        super.setHealth(this.getMaxHealth());
    }

    @Override
    public void setHealth(float health) {
        super.setHealth(this.getMaxHealth());
    }

    @Override
    public float getHealth() {
        return this.getMaxHealth();
    }

    @Override
    public void remove(Entity.RemovalReason reason) {
        if (reason == Entity.RemovalReason.KILLED
                || reason == Entity.RemovalReason.DISCARDED
                || reason == Entity.RemovalReason.CHANGED_DIMENSION) {
            System.out.println("[GOD] removal refused: " + reason);
            return;
        }
        super.remove(reason);
    }

    @Override
    public void setPos(double x, double y, double z) {
        if (isFarAway(x, z)) {
            System.out.println("[GOD] teleport refused");
            return;
        }
        super.setPos(x, y, z);
    }

    @Override
    public void moveTo(double x, double y, double z, float yRot, float xRot) {
        if (isFarAway(x, z)) {
            System.out.println("[GOD] teleport refused");
            return;
        }
        super.moveTo(x, y, z, yRot, xRot);
    }

    private static boolean isFarAway(double x, double z) {
        return Math.abs(x) > TELEPORT_LIMIT || Math.abs(z) > TELEPORT_LIMIT;
    }

    private void restoreTo(Vec3 p) {
        super.setPos(p.x, p.y, p.z);
    }

    public void knockback(double strength, double x, double z) {
    }

    public void push(double x, double y, double z) {
    }

    public void push(Entity entity) {
    }

    @Override
    public void setDeltaMovement(Vec3 motion) {
        if (motion.lengthSqr() > 9.0D) {
            return;
        }
        super.setDeltaMovement(motion);
    }

    // ---------------------------------------------------------------
    // Watchdog: brings GOD back if it is ever lost
    // ---------------------------------------------------------------

    public static void watchdog(ServerLevel server) {
        for (Anchor a : ANCHORS) {
            if (a.level != server) {
                continue;
            }
            Entity found = server.getEntity(a.uuid);
            if (found instanceof GodEntity god && !god.isRemoved()) {
                if (isFarAway(god.getX(), god.getZ()) || god.getY() < VOID_LIMIT) {
                    god.restoreTo(a.pos);
                }
                continue;
            }
            BlockPos at = new BlockPos((int) Math.floor(a.pos.x), (int) Math.floor(a.pos.y), (int) Math.floor(a.pos.z));
            if (!server.isLoaded(at)) {
                continue;
            }
            ANCHORS.remove(a);
            GodEntity copy = YinYangMod.GOD.get().create(server);
            if (copy == null) {
                continue;
            }
            copy.introDone = true;
            copy.moveTo(a.pos.x, a.pos.y, a.pos.z, 0.0F, 0.0F);
            server.addFreshEntity(copy);
            System.out.println("[GOD] restored");
        }
    }

    private void updateAnchor(ServerLevel server) {
        if (this.anchor == null) {
            this.anchor = new Anchor(server, this.getUUID(), this.position());
            ANCHORS.add(this.anchor);
        }
        this.anchor.uuid = this.getUUID();
        if (isFarAway(this.getX(), this.getZ()) || this.getY() < VOID_LIMIT) {
            this.restoreTo(this.anchor.pos);
        } else {
            this.anchor.pos = this.position();
        }
    }

    private static final class Anchor {
        final ServerLevel level;
        UUID uuid;
        Vec3 pos;

        Anchor(ServerLevel level, UUID uuid, Vec3 pos) {
            this.level = level;
            this.uuid = uuid;
            this.pos = pos;
        }
    }

    // ---------------------------------------------------------------
    // Behaviour
    // ---------------------------------------------------------------

    @Override
    public void aiStep() {
        super.aiStep();
        if (!(this.spawnLevel instanceof ServerLevel server)) {
            return;
        }

        for (ServerPlayer player : server.players()) {
            this.bossEvent.addPlayer(player);
        }

        updateAnchor(server);

        if (!introDone) {
            runIntro(server);
            return;
        }

        shieldPlayers(server);

        if (server.getGameTime() % 2 == 0) {
            drawAura(server, this.tickCount);
        }
        auraErase(server);
        if (server.getGameTime() % 10 == 0) {
            sweepObjects(server, AURA_RANGE);
        }

        LivingEntity target = this.getTarget();
        boolean fighting = target != null && target.isAlive();
        this.setNoGravity(fighting);

        if (punchCooldown > 0) {
            punchCooldown--;
        }
        if (fighting && punchCooldown == 0 && this.distanceToSqr(target) <= PUNCH_RANGE * PUNCH_RANGE) {
            punch(server, target);
            punchCooldown = PUNCH_COOLDOWN;
        }
        if (fighting && !(target instanceof Player) && this.distanceToSqr(target) <= AURA_RANGE * AURA_RANGE) {
            eraseLiving(target);
        } else if (fighting && target instanceof Player player) {
            player.setHealth(0.0F);
            player.die(this.damageSources().mobAttack(this));
        }

        // Ein Sof: charge, then purge every loaded entity in the dimension.
        if (judgementCharge >= 0) {
            judgementCharge(server, judgementCharge);
            judgementCharge++;
            if (judgementCharge >= JUDGEMENT_CHARGE) {
                beginEinSof(server);
                judgementCharge = -1;
                judgementCooldown = JUDGEMENT_INTERVAL;
            }
        } else if (!judgementQueue.isEmpty()) {
            drainQueue();
        } else if (judgementCooldown > 0) {
            judgementCooldown--;
        } else if (fighting) {
            judgementCharge = 0;
        }
    }

    /** Players near GOD take no damage from anything else. */
    private void shieldPlayers(ServerLevel server) {
        if (this.tickCount % 20 != 0) {
            return;
        }
        for (ServerPlayer player : server.players()) {
            if (player.distanceToSqr(this) <= 64.0D * 64.0D) {
                player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 60, 4, false, false));
            }
        }
    }

    /** Erases every living mob in range, nearest first, with no cap and no regard to health. */
    private void auraErase(ServerLevel server) {
        AABB area = this.getBoundingBox().inflate(AURA_RANGE);
        List<LivingEntity> found = server.getEntitiesOfClass(LivingEntity.class, area,
                e -> e != this && !(e instanceof Player) && !(e instanceof GodEntity) && !e.isRemoved());
        List<LivingEntity> mobs = new ArrayList<>(found);
        mobs.sort((a, b) -> Double.compare(this.distanceToSqr(a), this.distanceToSqr(b)));
        for (LivingEntity mob : mobs) {
            Vec3 at = mob.position().add(0, mob.getBbHeight() / 2.0D, 0);
            server.sendParticles(ParticleTypes.END_ROD, at.x, at.y, at.z, 4, 0.3D, 0.4D, 0.3D, 0.1D);
            boolean gone = eraseLiving(mob);
            if (!gone && reported.size() < 200 && reported.add(mob.getUUID())) {
                System.out.println("[GOD] could not remove " + mob.getClass().getName()
                        + " hp=" + mob.getHealth() + "/" + mob.getMaxHealth());
            }
        }
    }

    /** Removes a living mob by the most direct route, then kills it outright if it still stands. */
    private boolean eraseLiving(LivingEntity victim) {
        purge(victim);
        if (!victim.isRemoved()) {
            victim.setHealth(0.0F);
            victim.die(this.damageSources().mobAttack(this));
            purge(victim);
        }
        return victim.isRemoved();
    }

    /**
     * Removes an entity by the most direct route first. setRemoved() sets the removal flag
     * itself, so it bypasses mods that only change remove(). Yogiri and God Of Yinyang are
     * told to forget their watchdog anchors first, so they stay removed.
     */
    private static void purge(Entity e) {
        if (e instanceof YogiriTakatouEntity) {
            YogiriTakatouEntity.forget(e);
        }
        if (e instanceof GodOfYinyangEntity) {
            GodOfYinyangEntity.forget(e);
        }
        e.discard();
        if (!e.isRemoved()) {
            e.setRemoved(Entity.RemovalReason.DISCARDED);
        }
        if (!e.isRemoved()) {
            e.remove(Entity.RemovalReason.KILLED);
        }
        if (!e.isRemoved()) {
            e.setPos(e.getX(), -10_000.0D, e.getZ());
            e.discard();
        }
    }

    /** Non-living entities in range: markers, displays, projectiles, items and the like. */
    private void sweepObjects(ServerLevel server, double radius) {
        AABB area = this.getBoundingBox().inflate(radius);
        List<Entity> objects = server.getEntitiesOfClass(Entity.class, area,
                e -> e != this && !(e instanceof LivingEntity) && !(e instanceof GodEntity) && e != cameraMarker);
        for (Entity obj : objects) {
            purge(obj);
        }
    }

    private void punch(ServerLevel server, LivingEntity target) {
        this.swing(InteractionHand.MAIN_HAND);
        Vec3 hit = target.position().add(0, target.getBbHeight() / 2.0D, 0);
        server.sendParticles(ParticleTypes.EXPLOSION_EMITTER, hit.x, hit.y, hit.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        server.sendParticles(ParticleTypes.SWEEP_ATTACK, hit.x, hit.y, hit.z, 3, 0.4D, 0.4D, 0.4D, 0.0D);
        server.playSound(null, hit.x, hit.y, hit.z, SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.HOSTILE, 3.0F, 0.4F);
    }

    // ---------------------------------------------------------------
    // Ein Sof
    // ---------------------------------------------------------------

    /** Collects every loaded entity in the dimension. The queue is drained a few hundred at a time. */
    private void beginEinSof(ServerLevel server) {
        for (Entity e : server.getAllEntities()) {
            if (e == this || e instanceof Player || e instanceof GodEntity || e == cameraMarker) {
                continue;
            }
            judgementQueue.add(e);
        }
        server.sendParticles(ParticleTypes.EXPLOSION_EMITTER, this.getX(), this.getY() + 8.0D, this.getZ(),
                12, 6.0D, 6.0D, 6.0D, 0.0D);
        server.playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 6.0F, 0.4F);
        AABB box = this.getBoundingBox().inflate(160.0D);
        for (ServerPlayer player : server.players()) {
            if (player.getBoundingBox().intersects(box)) {
                player.connection.send(new ClientboundSetTitlesAnimationPacket(10, 60, 30));
                player.connection.send(new ClientboundSetTitleTextPacket(Component.literal("EIN SOF")));
                player.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal("Infinite light")));
                player.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 100, 0, false, false));
            }
        }
    }

    private void drainQueue() {
        for (int i = 0; i < PURGE_PER_TICK && !judgementQueue.isEmpty(); i++) {
            Entity e = judgementQueue.remove(judgementQueue.size() - 1);
            if (!e.isRemoved()) {
                purge(e);
            }
        }
    }

    private void judgementCharge(ServerLevel server, int t) {
        drawAura(server, t * 2);
        if (t % 10 == 0) {
            double a = this.random.nextDouble() * Math.PI * 2.0D;
            double r = 20.0D + this.random.nextDouble() * 40.0D;
            strike(server, this.getX() + Math.cos(a) * r, this.getY(), this.getZ() + Math.sin(a) * r);
        }
    }

    // ---------------------------------------------------------------
    // Cinematic intro
    // ---------------------------------------------------------------

    private void runIntro(ServerLevel server) {
        if (introTicks == 0) {
            beginIntro(server);
        }
        drawAura(server, introTicks);
        if (introTicks % 12 == 0) {
            double a = this.random.nextDouble() * Math.PI * 2.0D;
            double r = 14.0D + this.random.nextDouble() * 30.0D;
            strike(server, this.getX() + Math.cos(a) * r, this.getY(), this.getZ() + Math.sin(a) * r);
        }
        orbitCamera(introTicks);
        introTicks++;
        if (introTicks >= INTRO_TICKS) {
            endIntro(server);
        }
    }

    private void beginIntro(ServerLevel server) {
        cameraMarker = EntityType.MARKER.create(server);
        if (cameraMarker != null) {
            cameraMarker.moveTo(this.getX(), this.getY() + 6.0D, this.getZ() + 22.0D, 0.0F, 0.0F);
            server.addFreshEntity(cameraMarker);
        }
        for (ServerPlayer player : server.players()) {
            if (player.distanceToSqr(this) > INTRO_RANGE * INTRO_RANGE) {
                continue;
            }
            if (cameraMarker != null) {
                player.setCamera(cameraMarker);
            }
            player.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 120, 0, false, false));
            player.connection.send(new ClientboundSetTitlesAnimationPacket(30, 120, 50));
            player.connection.send(new ClientboundSetTitleTextPacket(Component.literal("GOD")));
            player.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal("I AM THAT I AM")));
        }
        server.playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.ENDER_DRAGON_GROWL, SoundSource.HOSTILE, 6.0F, 0.5F);
        server.playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 6.0F, 0.6F);
    }

    private void orbitCamera(int t) {
        if (cameraMarker == null) {
            return;
        }
        double progress = t / (double) INTRO_TICKS;
        double angle = progress * Math.PI * 2.0D;
        double radius = 22.0D - 8.0D * progress;
        double cx = this.getX();
        double cy = this.getY() + 9.0D;
        double cz = this.getZ();
        double camX = cx + Math.cos(angle) * radius;
        double camY = cy + 3.0D;
        double camZ = cz + Math.sin(angle) * radius;
        double dx = cx - camX;
        double dy = cy - camY;
        double dz = cz - camZ;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        cameraMarker.moveTo(camX, camY, camZ, yaw, pitch);
    }

    private void endIntro(ServerLevel server) {
        for (ServerPlayer player : server.players()) {
            player.setCamera(player);
        }
        if (cameraMarker != null) {
            cameraMarker.discard();
            cameraMarker = null;
        }
        introDone = true;
    }

    // ---------------------------------------------------------------
    // 3D effects built from particles: a tilted halo, wings that beat, a wireframe
    // sphere of darkness, and a rising light column
    // ---------------------------------------------------------------

    private void drawAura(ServerLevel server, int t) {
        double cx = this.getX();
        double cy = this.getY();
        double cz = this.getZ();
        double spin = t * 0.06D;

        // Halo: a ring tilted in 3D above the head
        double hy = cy + 17.0D;
        double tilt = 0.45D;
        for (int i = 0; i < 40; i++) {
            double a = i * Math.PI * 2 / 40 + spin;
            double x = Math.cos(a) * 6.0D;
            double y = Math.sin(a) * 6.0D;
            server.sendParticles(ParticleTypes.END_ROD,
                    cx + x, hy + y * Math.cos(tilt), cz + y * Math.sin(tilt), 1, 0, 0, 0, 0);
        }

        // Wings: feathers that sweep out and beat up and down
        double flap = Math.sin(t * 0.12D);
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < 12; i++) {
                double v = i / 11.0D;
                double x = cx + side * (2.0D + 9.0D * v);
                double y = cy + 8.0D + 6.0D * Math.sin(Math.PI * v) + flap * 2.0D * v;
                double z = cz - 1.0D - 3.0D * v;
                server.sendParticles(ParticleTypes.END_ROD, x, y, z, 1, 0, 0, 0, 0);
                server.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, x, y - 1.5D * (1.0D - v), z, 1, 0, 0, 0, 0);
            }
        }

        // Wireframe sphere of darkness around the body
        for (int lat = 0; lat < 5; lat++) {
            double phi = (lat - 2) * 0.5D;
            double ringR = 4.0D * Math.cos(phi);
            double ringY = cy + 9.0D + 4.0D * Math.sin(phi);
            for (int k = 0; k < 12; k++) {
                double a = k * Math.PI * 2 / 12 + spin;
                server.sendParticles(ParticleTypes.SQUID_INK,
                        cx + Math.cos(a) * ringR, ringY, cz + Math.sin(a) * ringR, 1, 0, 0, 0, 0);
            }
        }

        // Light column rising into the sky
        for (int h = 0; h < 8; h++) {
            double y = cy + ((h * 10.0D + t * 3.0D) % 80.0D);
            server.sendParticles(ParticleTypes.END_ROD, cx, y, cz, 1, 0.3D, 0.0D, 0.3D, 0.0D);
        }
    }

    private void strike(ServerLevel server, double x, double y, double z) {
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(server);
        if (bolt != null) {
            bolt.moveTo(x, y, z);
            bolt.setVisualOnly(true);
            server.addFreshEntity(bolt);
        }
    }

    // ---------------------------------------------------------------
    // GeckoLib animation
    // ---------------------------------------------------------------

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 5, state ->
                state.setAndContinue(this.getAttackAnim(0.0F) > 0.0F
                        ? RawAnimation.begin().thenLoop("punch")
                        : this.getTarget() != null
                                ? RawAnimation.begin().thenLoop("attack")
                                : RawAnimation.begin().thenLoop("idle"))));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
