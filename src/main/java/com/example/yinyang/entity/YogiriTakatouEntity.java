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
 * Yogiri Takatou, THE END form. Cannot be damaged, killed or removed by normal routes,
 * ignores peaceful despawning, and erases every mob in range (health is never checked).
 * Two white eyes glow in the dark.
 */
public class YogiriTakatouEntity extends Monster implements GeoEntity {

    private static final float SCALE = 6.0F;
    private static final double ERASE_RANGE = 48.0D;
    private static final double AURA_RANGE = 64.0D;
    private static final double PUNCH_RANGE = 6.0D;
    private static final int PUNCH_COOLDOWN = 6;
    private static final double TELEPORT_LIMIT = 30_000_000.0D;
    private static final double VOID_LIMIT = -100.0D;
    private static final int INTRO_TICKS = 160;
    private static final double INTRO_RANGE = 128.0D;
    private static final int FINALE_INTERVAL = 240;
    private static final int FINALE_CHARGE = 80;
    private static final double FINALE_RADIUS = 80.0D;
    private static final List<Anchor> ANCHORS = new CopyOnWriteArrayList<>();

    private final ServerBossEvent bossEvent = new ServerBossEvent(
            Component.literal("Yogiri Takatou ?/?"),
            BossEvent.BossBarColor.PURPLE,
            BossEvent.BossBarOverlay.PROGRESS);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final Level spawnLevel;
    private boolean introDone = false;
    private int introTicks = 0;
    private Marker cameraMarker;
    private Anchor anchor;
    private int finaleCooldown = 200;
    private int finaleCharge = -1;
    private int punchCooldown = 0;
    private final Set<UUID> reported = new HashSet<>();

    public YogiriTakatouEntity(EntityType<? extends Monster> type, Level level) {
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
                .add(Attributes.FOLLOW_RANGE, 96.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(1, new MoveTowardsTargetGoal(this, 1.0D, 96.0F));
        this.goalSelector.addGoal(2, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, LivingEntity.class, true,
                target -> target.isAlive() && !(target instanceof YogiriTakatouEntity)
                        && !(target instanceof GodEntity)));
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
    // Invulnerability: damage, health, death, removal, teleport, knockback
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
        System.out.println("[Yogiri Takatou] death refused");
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
            System.out.println("[Yogiri Takatou] removal refused: " + reason);
            return;
        }
        super.remove(reason);
    }

    @Override
    public void setPos(double x, double y, double z) {
        if (isFarAway(x, z)) {
            System.out.println("[Yogiri Takatou] teleport refused");
            return;
        }
        super.setPos(x, y, z);
    }

    @Override
    public void moveTo(double x, double y, double z, float yRot, float xRot) {
        if (isFarAway(x, z)) {
            System.out.println("[Yogiri Takatou] teleport refused");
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
    // Watchdog: brings the boss back if it is ever lost
    // ---------------------------------------------------------------

    public static void watchdog(ServerLevel server) {
        for (Anchor a : ANCHORS) {
            if (a.level != server) {
                continue;
            }
            Entity found = server.getEntity(a.uuid);
            if (found instanceof YogiriTakatouEntity boss && !boss.isRemoved()) {
                if (isFarAway(boss.getX(), boss.getZ()) || boss.getY() < VOID_LIMIT) {
                    boss.restoreTo(a.pos);
                }
                continue;
            }
            BlockPos at = new BlockPos((int) Math.floor(a.pos.x), (int) Math.floor(a.pos.y), (int) Math.floor(a.pos.z));
            if (!server.isLoaded(at)) {
                continue;
            }
            ANCHORS.remove(a);
            YogiriTakatouEntity copy = YinYangMod.YOGIRI.get().create(server);
            if (copy == null) {
                continue;
            }
            copy.introDone = true;
            copy.moveTo(a.pos.x, a.pos.y, a.pos.z, 0.0F, 0.0F);
            server.addFreshEntity(copy);
            System.out.println("[Yogiri Takatou] missing boss restored");
        }
    }

    /** Called by GOD when it removes this boss: the watchdog stops bringing it back. */
    public static void forget(Entity e) {
        ANCHORS.removeIf(a -> a.uuid.equals(e.getUUID()));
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

        drawHeadEyes(server);
        auraErase(server);

        if (server.getGameTime() % 10 == 0) {
            sweepObjects(server, ERASE_RANGE);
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

        // Targeted erase: players included.
        if (fighting && this.distanceToSqr(target) <= ERASE_RANGE * ERASE_RANGE) {
            erase(server, target);
        }

        if (finaleCharge >= 0) {
            finaleChargeEffect(server, finaleCharge);
            finaleCharge++;
            if (finaleCharge >= FINALE_CHARGE) {
                finale(server);
                finaleCharge = -1;
                finaleCooldown = FINALE_INTERVAL;
            }
        } else if (finaleCooldown > 0) {
            finaleCooldown--;
        } else if (fighting) {
            finaleCharge = 0;
        }
    }

    /**
     * Erases every mob in range, nearest first, whether or not it is the current target and
     * however strong it is. Health is never checked. Players are left to the targeted erase.
     * A mob that survives is reported once, by its class name, so the responsible mod is visible.
     */
    private void auraErase(ServerLevel server) {
        AABB area = this.getBoundingBox().inflate(AURA_RANGE);
        List<LivingEntity> found = server.getEntitiesOfClass(LivingEntity.class, area,
                e -> e != this && !(e instanceof Player) && !(e instanceof YogiriTakatouEntity)
                && !(e instanceof GodEntity) && !e.isRemoved());
        List<LivingEntity> mobs = new ArrayList<>(found);
        mobs.sort((a, b) -> Double.compare(this.distanceToSqr(a), this.distanceToSqr(b)));
        for (LivingEntity mob : mobs) {
            Vec3 at = mob.position().add(0, mob.getBbHeight() / 2.0D, 0);
            server.sendParticles(ParticleTypes.REVERSE_PORTAL, at.x, at.y, at.z, 6, 0.3D, 0.4D, 0.3D, 0.2D);
            boolean gone = eraseMob(mob);
            if (!gone && reported.size() < 200 && reported.add(mob.getUUID())) {
                System.out.println("[Yogiri Takatou] could not remove " + mob.getClass().getName()
                        + " hp=" + mob.getHealth() + "/" + mob.getMaxHealth());
            }
        }
    }

    // ---------------------------------------------------------------
    // Two glowing white eyes in the dark
    // ---------------------------------------------------------------

    private void drawHeadEyes(ServerLevel server) {
        if (this.tickCount % 80 < 4) {
            return; // a brief blink
        }
        double yaw = Math.toRadians(this.getYRot());
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double rx = -fz;
        double rz = fx;
        double hx = this.getX() + fx * 0.6D;
        double hy = this.getY() + 8.6D;
        double hz = this.getZ() + fz * 0.6D;
        for (int side = -1; side <= 1; side += 2) {
            double ex = hx + rx * 0.7D * side;
            double ez = hz + rz * 0.7D * side;
            server.sendParticles(ParticleTypes.END_ROD, ex, hy, ez, 3, 0.05D, 0.05D, 0.05D, 0.0D);
        }
    }

    // ---------------------------------------------------------------
    // Cinematic intro: darkness, a vortex, the eyes, and a camera orbit
    // ---------------------------------------------------------------

    private void runIntro(ServerLevel server) {
        if (introTicks == 0) {
            beginIntro(server);
        }
        vortex(server, introTicks);
        drawHeadEyes(server);
        orbitCamera(introTicks);
        introTicks++;
        if (introTicks >= INTRO_TICKS) {
            endIntro(server);
        }
    }

    private void beginIntro(ServerLevel server) {
        cameraMarker = EntityType.MARKER.create(server);
        if (cameraMarker != null) {
            cameraMarker.moveTo(this.getX(), this.getY() + 4.0D, this.getZ() + 14.0D, 0.0F, 0.0F);
            server.addFreshEntity(cameraMarker);
        }
        for (ServerPlayer player : server.players()) {
            if (player.distanceToSqr(this) > INTRO_RANGE * INTRO_RANGE) {
                continue;
            }
            if (cameraMarker != null) {
                player.setCamera(cameraMarker);
            }
            player.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 100, 0, false, false));
            player.connection.send(new ClientboundSetTitlesAnimationPacket(20, 100, 40));
            player.connection.send(new ClientboundSetTitleTextPacket(Component.literal("Yogiri Takatou")));
            player.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal("THE END")));
        }
        server.playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 5.0F, 0.5F);
    }

    private void orbitCamera(int t) {
        if (cameraMarker == null) {
            return;
        }
        double progress = t / (double) INTRO_TICKS;
        double angle = progress * Math.PI * 2.0D;
        double radius = 16.0D - 8.0D * progress;
        double cx = this.getX();
        double cy = this.getY() + 4.5D;
        double cz = this.getZ();
        double camX = cx + Math.cos(angle) * radius;
        double camY = cy + 2.0D + Math.sin(progress * Math.PI) * 3.0D;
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
    // Vortex: a spiral of portal light rising around the boss
    // ---------------------------------------------------------------

    private void vortex(ServerLevel server, int t) {
        double cx = this.getX();
        double cz = this.getZ();
        double base = this.getY();
        for (int i = 0; i < 16; i++) {
            double phase = (i / 16.0D + t * 0.02D) % 1.0D;
            double a = phase * Math.PI * 4.0D + t * 0.15D;
            double r = 2.0D + phase * 6.0D;
            double y = base + phase * 14.0D;
            server.sendParticles(ParticleTypes.PORTAL,
                    cx + Math.cos(a) * r, y, cz + Math.sin(a) * r, 2, 0.1D, 0.1D, 0.1D, 0.3D);
        }
        server.sendParticles(ParticleTypes.REVERSE_PORTAL, cx, base + 4.5D, cz, 6, 0.6D, 1.2D, 0.6D, 0.2D);
    }

    // ---------------------------------------------------------------
    // Punch and erase
    // ---------------------------------------------------------------

    private void punch(ServerLevel server, LivingEntity target) {
        this.swing(InteractionHand.MAIN_HAND);
        Vec3 hit = target.position().add(0, target.getBbHeight() / 2.0D, 0);
        server.sendParticles(ParticleTypes.EXPLOSION, hit.x, hit.y, hit.z, 2, 0.3D, 0.3D, 0.3D, 0.0D);
        server.sendParticles(ParticleTypes.SWEEP_ATTACK, hit.x, hit.y, hit.z, 3, 0.4D, 0.4D, 0.4D, 0.0D);
        server.playSound(null, hit.x, hit.y, hit.z, SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.HOSTILE, 2.0F, 0.5F);
    }

    private void erase(ServerLevel server, LivingEntity victim) {
        Vec3 center = victim.position().add(0, victim.getBbHeight() / 2.0D, 0);
        server.sendParticles(ParticleTypes.REVERSE_PORTAL, center.x, center.y, center.z, 30, 0.5D, 0.8D, 0.5D, 0.2D);
        server.playSound(null, center.x, center.y, center.z,
                SoundEvents.ENDERMAN_SCREAM, SoundSource.HOSTILE, 1.5F, 0.8F);
        if (victim instanceof Player player) {
            player.setHealth(0.0F);
            player.die(this.damageSources().mobAttack(this));
        } else {
            eraseMob(victim);
        }
    }

    /**
     * Removes an entity by the most direct route first. setRemoved() sets the removal flag
     * itself, so it bypasses any mod that only changes remove(). If that is not enough, it
     * tries remove(), then throws the entity far below the world as a last resort.
     */
    private static void purge(Entity e) {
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

    /** Living mobs: purge first, then kill outright if they are still standing. Returns true if gone. */
    private boolean eraseMob(LivingEntity victim) {
        purge(victim);
        if (!victim.isRemoved()) {
            victim.setHealth(0.0F);
            victim.die(this.damageSources().mobAttack(this));
            purge(victim);
        }
        return victim.isRemoved();
    }

    /**
     * Removes every entity that is not alive and not a boss: markers, display entities,
     * projectiles, boats, items and anything else with no hitbox. Players are not touched here.
     */
    private void sweepObjects(ServerLevel server, double radius) {
        AABB area = this.getBoundingBox().inflate(radius);
        List<Entity> objects = server.getEntitiesOfClass(Entity.class, area,
                e -> e != this
                        && !(e instanceof LivingEntity)
                        && !(e instanceof YogiriTakatouEntity)
                        && !(e instanceof GodOfYinyangEntity)
                        && !(e instanceof GodEntity)
                        && e != cameraMarker);
        for (Entity obj : objects) {
            purge(obj);
        }
    }

    // ---------------------------------------------------------------
    // Finale
    // ---------------------------------------------------------------

    private void finaleChargeEffect(ServerLevel server, int t) {
        vortex(server, t + 100);
        drawHeadEyes(server);
        if (t % 8 == 0) {
            server.playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.BEACON_AMBIENT, SoundSource.HOSTILE, 2.0F, 0.4F + t * 0.01F);
        }
    }

    private void finale(ServerLevel server) {
        double cx = this.getX();
        double cy = this.getY() + 4.5D;
        double cz = this.getZ();

        server.sendParticles(ParticleTypes.EXPLOSION_EMITTER, cx, cy, cz, 10, 4.0D, 4.0D, 4.0D, 0.0D);
        server.playSound(null, cx, cy, cz, SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 5.0F, 0.5F);

        for (int ring = 1; ring <= 30; ring++) {
            double radius = ring * 2.6D;
            for (int i = 0; i < 24; i++) {
                double a = i * Math.PI * 2 / 24;
                server.sendParticles(ParticleTypes.REVERSE_PORTAL,
                        cx + Math.cos(a) * radius, this.getY() + 0.2D, cz + Math.sin(a) * radius,
                        1, 0, 0, 0, 0);
            }
        }

        for (ServerPlayer player : server.players()) {
            if (player.distanceToSqr(this) <= FINALE_RADIUS * FINALE_RADIUS) {
                player.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 100, 0, false, false));
            }
        }

        sweepObjects(server, FINALE_RADIUS);

        AABB area = this.getBoundingBox().inflate(FINALE_RADIUS);
        List<LivingEntity> victims = server.getEntitiesOfClass(LivingEntity.class, area,
                e -> e != this && !(e instanceof YogiriTakatouEntity) && !(e instanceof GodEntity) && !e.isRemoved());
        for (LivingEntity victim : victims) {
            LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(server);
            if (bolt != null) {
                bolt.moveTo(victim.getX(), victim.getY(), victim.getZ());
                bolt.setVisualOnly(true);
                server.addFreshEntity(bolt);
            }
            erase(server, victim);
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
