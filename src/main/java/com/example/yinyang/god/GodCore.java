package com.example.yinyang.god;

import com.example.yinyang.YinYangMod;
import com.example.yinyang.entity.GodOfYinyangEntity;
import com.example.yinyang.entity.YogiriTakatouEntity;
import com.example.yinyang.network.GodNetwork;
import com.example.yinyang.network.GodStatePacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * GOD as a state, not an entity. Nothing here is a Minecraft entity, so entity-based removal,
 * kill commands, hitboxes and health do not apply to it. It lives in this class, is driven by
 * the server tick, and is awakened once by the GOD Relic. Once awake it cannot be awakened
 * again, and its position is fixed.
 *
 * Skills:
 *  [0] EIN SOF: infinite damage to everything within 50 blocks.
 *  [1] AZATHOTH: gathers everything within 64 blocks, freezes it, locks its health at 1, then erases it.
 *  [2] I AM THAT I AM: runs die() on every mob within 128 blocks, then erases it.
 *  [3] NONBEING: die(), then erases through the normal leave-level events.
 *  [4] EXILE: teleports everything within 96 blocks to x = 1,000,000,000, then erases it.
 *  [5] UNMAKING: sets every block within 32 blocks to air (fluids and block entities go with it).
 *  [6] UNWRITTEN: wipes the stored data of every block entity within 32 blocks.
 *  [7] PREDECESSOR: erases every loaded Yogiri Takatou and God Of Yinyang.
 *  [8] OMNICIDE: erases every loaded entity in the dimension, plus the blocks around (UNMAKING).
 *  [9] ABSOLUTE INFINITY: a 15-second charge, then EIN SOF at 256 blocks, PREDECESSOR, OMNICIDE, UNMAKING.
 *
 * Attacks: punch, kick, strike, slam, beam. Each deals infinite damage, then erases its target.
 * Players are never targeted or changed.
 */
public final class GodCore {

    private static final double AURA = 96.0D;
    private static final int INTRO_TICKS = 200;
    private static final double INTRO_RANGE = 160.0D;
    private static final int CHARGE_TICKS = 300;
    private static final int PULL_TICKS = 80;
    private static final int PURGE_PER_TICK = 150;
    private static final int BLOCK_RADIUS = 32;
    private static final int END_CHARGE = 200;
    private static final int END_RADIUS = 48;
    private static final int AUTO_END_TICKS = 12000;
    private static final Set<UUID> reported = new HashSet<>();
    private static final ServerBossEvent BOSS_BAR = new ServerBossEvent(
            Component.literal("GOD - Absolute Infinity"),
            BossEvent.BossBarColor.WHITE,
            BossEvent.BossBarOverlay.PROGRESS);
    private static final String[] LINES = {
            "Your world is paper.",
            "I AM THAT I AM.",
            "Nothing here was ever real.",
            "Ein Sof. Infinite light.",
            "Be still. You were never here."};
    private static final int BLOCKS_PER_TICK = 3000;
    private static final int MODE_NONE = 0;
    private static final int MODE_ERASE = 1;
    private static final int MODE_WIPE = 2;
    private static final int S_ABSOLUTE = 9;
    private static final int[] SKILL_COOLDOWN = {160, 360, 300, 300, 200, 600, 600, 360, 600, 1800};
    private static final int[] RANDOM_SKILLS = {0, 1, 2, 3, 4, 5, 6, 7, 8};
    private static final int[] ATTACK_COOLDOWN = {6, 20, 30, 60, 40};

    private static ServerLevel level;
    private static Vec3 center = Vec3.ZERO;
    private static boolean active = false;
    private static boolean ended = false;
    private static boolean voidMode = false;
    private static int erasedCount = 0;
    private static int endTicks = -1;
    private static int teleportCooldown = 0;
    private static int speechCooldown = 0;
    private static int blockRadius = BLOCK_RADIUS;
    private static boolean introDone = false;
    private static int introTicks = 0;
    private static int ticks = 0;
    private static Marker cameraMarker;
    private static int chargeTicks = -1;
    private static int pullTicks = 0;
    private static BlockPos blockCenter;
    private static int blockMode = MODE_NONE;
    private static int blockIndex = 0;
    private static final int[] skillCd = new int[10];
    private static final int[] attackCd = new int[5];
    private static final List<Entity> pullList = new ArrayList<>();
    private static final List<Entity> omnicideQueue = new ArrayList<>();
    private static final List<Entity> isolateQueue = new ArrayList<>();
    private static final RandomSource RNG = RandomSource.create();

    private GodCore() {
    }

    public static boolean isActive() {
        return active;
    }

    /** Awakens GOD at the given position. Does nothing if GOD is already awake. */
    public static void activate(ServerLevel lvl, Vec3 at) {
        if (active || ended) {
            return;
        }
        level = lvl;
        center = at;
        active = true;
        introDone = false;
        introTicks = 0;
        ticks = 0;
        chargeTicks = -1;
        pullTicks = 0;
        blockMode = MODE_NONE;
        pullList.clear();
        omnicideQueue.clear();
        Arrays.fill(skillCd, 0);
        Arrays.fill(attackCd, 0);
        BOSS_BAR.removeAllPlayers();
        BOSS_BAR.setVisible(true);
        broadcast();
        say("I AM THAT I AM.");
    }

    /** Called every server tick. */
    public static void tick() {
        if (!active || level == null) {
            return;
        }
        if (endTicks >= 0) {
            theEnd();
            return;
        }
        ticks++;
        updateBossBar();
        if (!introDone) {
            aura();
            runIntro();
            return;
        }
        if (ticks % 100 == 0 && erasedCount > 0) {
            say("erased " + erasedCount + " entities");
            erasedCount = 0;
        }
        if (ticks == AUTO_END_TICKS) {
            beginTheEnd();
        }
        if (ticks % 100 == 0) {
            broadcast();
        }
        tickCooldowns();
        if (ticks % 2 == 0) {
            drawAura(ticks);
        }

        LivingEntity target = nearestTarget(128.0D);
        if (teleportCooldown > 0) {
            teleportCooldown--;
        }
        if (speechCooldown > 0) {
            speechCooldown--;
        }
        if (target != null) {
            move(target);
            if (speechCooldown == 0) {
                say(LINES[RNG.nextInt(LINES.length)]);
                speechCooldown = 300;
            }
            runAttacks(target);
            if (RNG.nextInt(20) == 0) {
                castRandom();
            }
        }

        aura();
        if (ticks % 10 == 0) {
            sweepObjects(AURA);
        }
        drainPull();
        drainQueue();
        drainBlocks();

        if (chargeTicks >= 0) {
            absoluteCharge(chargeTicks);
            chargeTicks++;
            if (chargeTicks >= CHARGE_TICKS) {
                absoluteRelease();
                chargeTicks = -1;
                skillCd[S_ABSOLUTE] = SKILL_COOLDOWN[S_ABSOLUTE];
            }
        } else if (target != null && skillCd[S_ABSOLUTE] == 0) {
            chargeTicks = 0;
        }
    }

    private static void broadcast() {
        if (level == null) {
            return;
        }
        for (ServerPlayer p : level.players()) {
            GodNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p),
                    new GodStatePacket(active, voidMode, center.x, center.y, center.z));
        }
    }

    private static void tickCooldowns() {
        for (int i = 0; i < skillCd.length; i++) {
            if (skillCd[i] > 0) {
                skillCd[i]--;
            }
        }
        for (int i = 0; i < attackCd.length; i++) {
            if (attackCd[i] > 0) {
                attackCd[i]--;
            }
        }
    }

    // ---------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------

    private static AABB box(double r) {
        return new AABB(center.x - r, center.y - r, center.z - r, center.x + r, center.y + r, center.z + r);
    }

    /** Anything GOD may act on: every entity except players and its own camera marker. */
    private static boolean isTarget(Entity e) {
        return e != cameraMarker && !(e instanceof Player) && !e.isRemoved();
    }

    private static DamageSource src() {
        return level.damageSources().generic();
    }

    private static LivingEntity nearestTarget(double r) {
        LivingEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (LivingEntity l : level.getEntitiesOfClass(LivingEntity.class, box(r), GodCore::isTarget)) {
            double d = l.position().distanceToSqr(center);
            if (d < bestD) {
                bestD = d;
                best = l;
            }
        }
        return best;
    }

    /** Removes an entity. With leaveEvents set, discard() runs first so leave-level events fire. */
    private static void purge(Entity e, boolean leaveEvents) {
        if (e instanceof YogiriTakatouEntity) {
            YogiriTakatouEntity.forget(e);
        }
        if (e instanceof GodOfYinyangEntity) {
            GodOfYinyangEntity.forget(e);
        }
        if (leaveEvents) {
            e.discard();
        }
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

    /** Infinite damage, then die(), then erase. */
    private static void obliterate(LivingEntity v, boolean leaveEvents) {
        if (!isTarget(v)) {
            return;
        }
        DamageSource s = src();
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, v.getX(), v.getY() + v.getBbHeight() / 2.0D, v.getZ(),
                8, 0.4D, 0.6D, 0.4D, 0.2D);
        v.hurt(s, Float.MAX_VALUE);
        if (!v.isRemoved()) {
            v.setHealth(0.0F);
            v.die(s);
        }
        purge(v, leaveEvents);
    }

    private static void sweepObjects(double r) {
        for (Entity e : level.getEntitiesOfClass(Entity.class, box(r),
                e2 -> isTarget(e2) && !(e2 instanceof LivingEntity))) {
            purge(e, false);
        }
    }

    // ---------------------------------------------------------------
    // Aura: erases every living mob in range, nearest first
    // ---------------------------------------------------------------

    private static void aura() {
        List<LivingEntity> mobs = new ArrayList<>(level.getEntitiesOfClass(LivingEntity.class, box(AURA), GodCore::isTarget));
        mobs.sort((a, b) -> Double.compare(a.position().distanceToSqr(center), b.position().distanceToSqr(center)));
        for (LivingEntity mob : mobs) {
            obliterate(mob, false);
            if (mob.isRemoved()) {
                erasedCount++;
            } else if (reported.size() < 200 && reported.add(mob.getUUID())) {
                String name = mob.getClass().getName();
                System.out.println("[GOD] could not remove " + name);
                say("could not remove " + name);
            }
        }
    }

    // ---------------------------------------------------------------
    // Attacks
    // ---------------------------------------------------------------

    private static void runAttacks(LivingEntity target) {
        Vec3 d = target.position().subtract(center);
        Vec3 fwd = new Vec3(d.x, 0.0D, d.z);
        if (fwd.lengthSqr() < 1.0E-6D) {
            fwd = new Vec3(1.0D, 0.0D, 0.0D);
        }
        fwd = fwd.normalize();

        if (attackCd[0] == 0 && target.position().distanceToSqr(center) <= 8.0D * 8.0D) {
            level.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.HOSTILE, 3.0F, 0.4F);
            obliterate(target, false);
            attackCd[0] = ATTACK_COOLDOWN[0];
        }
        if (attackCd[1] == 0) {
            kick(fwd);
            attackCd[1] = ATTACK_COOLDOWN[1];
        }
        if (attackCd[2] == 0) {
            strike(fwd);
            attackCd[2] = ATTACK_COOLDOWN[2];
        }
        if (attackCd[3] == 0) {
            slam();
            attackCd[3] = ATTACK_COOLDOWN[3];
        }
        if (attackCd[4] == 0) {
            beam(target);
            attackCd[4] = ATTACK_COOLDOWN[4];
        }
    }

    /** Kick: everything in a 6-block cone in front is thrown to x = 1,000,000,000 and erased. */
    private static void kick(Vec3 fwd) {
        for (Entity e : level.getEntitiesOfClass(Entity.class, box(6.0D), GodCore::isTarget)) {
            Vec3 d = e.position().subtract(center);
            double dist = Math.sqrt(d.x * d.x + d.z * d.z);
            if (dist < 0.01D || dist > 6.0D) {
                continue;
            }
            if ((d.x * fwd.x + d.z * fwd.z) / dist > 0.5D) {
                e.setPos(1.0E9D, 0.0D, 0.0D);
                purge(e, false);
            }
        }
    }

    /** Strike: everything in a 10-block arc of 90 degrees in front takes infinite damage. */
    private static void strike(Vec3 fwd) {
        for (LivingEntity v : level.getEntitiesOfClass(LivingEntity.class, box(10.0D), GodCore::isTarget)) {
            Vec3 d = v.position().subtract(center);
            double dist = Math.sqrt(d.x * d.x + d.z * d.z);
            if (dist < 0.01D || dist > 10.0D) {
                continue;
            }
            if ((d.x * fwd.x + d.z * fwd.z) / dist > 0.707D) {
                obliterate(v, false);
            }
        }
        ring(ParticleTypes.END_ROD, center.x, center.y + 4.5D, center.z, 6.0D, 24);
    }

    /** Slam: a shockwave hits everything within 12 blocks. */
    private static void slam() {
        for (LivingEntity v : level.getEntitiesOfClass(LivingEntity.class, box(12.0D), GodCore::isTarget)) {
            obliterate(v, false);
        }
        shockwave(12.0D);
        level.playSound(null, center.x, center.y, center.z, SoundEvents.GENERIC_EXPLODE, SoundSource.HOSTILE, 4.0F, 0.5F);
    }

    /** Beam: a 128-block line toward the target. Everything it passes through takes infinite damage. */
    private static void beam(LivingEntity target) {
        Vec3 head = center.add(0.0D, 9.0D, 0.0D);
        Vec3 dir = target.position().add(0.0D, target.getBbHeight() / 2.0D, 0.0D).subtract(head);
        if (dir.lengthSqr() < 1.0E-6D) {
            return;
        }
        dir = dir.normalize();
        Set<LivingEntity> hit = new LinkedHashSet<>();
        for (double s = 0.0D; s <= 128.0D; s += 1.0D) {
            Vec3 p = head.add(dir.scale(s));
            if (s % 2.0D == 0.0D) {
                level.sendParticles(ParticleTypes.END_ROD, p.x, p.y, p.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
            hit.addAll(level.getEntitiesOfClass(LivingEntity.class, new AABB(p, p).inflate(1.0D), GodCore::isTarget));
        }
        for (LivingEntity v : hit) {
            obliterate(v, false);
        }
        level.playSound(null, head.x, head.y, head.z, SoundEvents.BEACON_POWER_SELECT, SoundSource.HOSTILE, 3.0F, 0.5F);
    }

    // ---------------------------------------------------------------
    // Skills
    // ---------------------------------------------------------------

    private static void castRandom() {
        List<Integer> ready = new ArrayList<>();
        for (int id : RANDOM_SKILLS) {
            if (skillCd[id] == 0) {
                ready.add(id);
            }
        }
        if (!ready.isEmpty()) {
            cast(ready.get(RNG.nextInt(ready.size())));
        }
    }

    private static void cast(int id) {
        skillCd[id] = SKILL_COOLDOWN[id];
        switch (id) {
            case 0 -> einSof(50.0D);
            case 1 -> startPull();
            case 2 -> iAmThatIAm();
            case 3 -> nonbeing();
            case 4 -> exile(96.0D);
            case 5 -> startBlocks(MODE_ERASE);
            case 6 -> startBlocks(MODE_WIPE);
            case 7 -> predecessor();
            case 8 -> omnicide();
            default -> {
            }
        }
    }

    /** [0] EIN SOF: infinite damage to everything within the radius, objects included. */
    private static void einSof(double r) {
        for (LivingEntity v : level.getEntitiesOfClass(LivingEntity.class, box(r), GodCore::isTarget)) {
            obliterate(v, false);
        }
        for (Entity o : level.getEntitiesOfClass(Entity.class, box(r), e -> isTarget(e) && !(e instanceof LivingEntity))) {
            purge(o, false);
        }
        shockwave(r);
        level.playSound(null, center.x, center.y, center.z, SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 6.0F, 0.4F);
    }

    /** [1] AZATHOTH: gathers everything within 64 blocks, freezes it, locks its health at 1, then erases it. */
    private static void startPull() {
        pullList.clear();
        pullList.addAll(level.getEntitiesOfClass(Entity.class, box(64.0D), GodCore::isTarget));
        pullTicks = PULL_TICKS;
        level.playSound(null, center.x, center.y, center.z, SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 5.0F, 0.6F);
    }

    private static void drainPull() {
        if (pullTicks <= 0) {
            return;
        }
        Vec3 c = center.add(0.0D, 4.5D, 0.0D);
        pullTicks--;
        for (Entity e : pullList) {
            if (!isTarget(e)) {
                continue;
            }
            Vec3 p = e.position();
            Vec3 np = p.add(c.subtract(p).scale(0.25D));
            e.setPos(np.x, np.y, np.z);
            e.setDeltaMovement(Vec3.ZERO);
            if (e instanceof Mob mob) {
                mob.setNoAi(true);
            }
            if (e instanceof LivingEntity living) {
                living.setHealth(1.0F);
            }
        }
        if (pullTicks == 0) {
            for (Entity e : pullList) {
                if (!isTarget(e)) {
                    continue;
                }
                if (e instanceof LivingEntity living) {
                    obliterate(living, false);
                } else {
                    purge(e, false);
                }
            }
            pullList.clear();
        }
    }

    /** [2] I AM THAT I AM: runs die() on every mob within 128 blocks, then erases it. */
    private static void iAmThatIAm() {
        for (LivingEntity v : level.getEntitiesOfClass(LivingEntity.class, box(128.0D), GodCore::isTarget)) {
            if (isTarget(v)) {
                v.die(src());
                purge(v, false);
            }
        }
        shockwave(128.0D);
        level.playSound(null, center.x, center.y, center.z, SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 6.0F, 0.3F);
    }

    /** [3] NONBEING: die(), then erases through the normal leave-level events. */
    private static void nonbeing() {
        for (LivingEntity v : level.getEntitiesOfClass(LivingEntity.class, box(128.0D), GodCore::isTarget)) {
            if (isTarget(v)) {
                v.die(src());
                purge(v, true);
            }
        }
        shockwave(128.0D);
    }

    /** [4] EXILE: teleports everything within the radius to x = 1,000,000,000, then erases it. */
    private static void exile(double r) {
        for (Entity e : level.getEntitiesOfClass(Entity.class, box(r), GodCore::isTarget)) {
            e.setPos(1.0E9D, 0.0D, 0.0D);
            purge(e, false);
        }
        shockwave(r);
    }

    /** [5] UNMAKING and [6] UNWRITTEN walk the cube of blocks around GOD over several ticks. */
    private static void startBlocks(int mode) {
        startBlocks(mode, BLOCK_RADIUS);
    }

    private static void startBlocks(int mode, int radius) {
        blockRadius = radius;
        blockCenter = new BlockPos((int) Math.floor(center.x), (int) Math.floor(center.y), (int) Math.floor(center.z));
        blockMode = mode;
        blockIndex = 0;
    }

    private static void drainBlocks() {
        if (blockMode == MODE_NONE || blockCenter == null) {
            return;
        }
        int size = blockRadius * 2 + 1;
        int total = size * size * size;
        for (int n = 0; n < BLOCKS_PER_TICK && blockIndex < total; n++, blockIndex++) {
            int i = blockIndex;
            BlockPos pos = blockCenter.offset(i % size - blockRadius, i / (size * size) - blockRadius,
                    (i / size) % size - blockRadius);
            if (!level.isLoaded(pos)) {
                continue;
            }
            if (blockMode == MODE_ERASE) {
                if (!level.getBlockState(pos).isAir()) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
                }
            } else if (level.getBlockEntity(pos) != null) {
                level.removeBlockEntity(pos);
            }
        }
        if (blockIndex >= total) {
            blockMode = MODE_NONE;
            blockCenter = null;
        }
    }

    /** [7] PREDECESSOR: erases every loaded Yogiri Takatou and God Of Yinyang. */
    private static void predecessor() {
        List<Entity> targets = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof YogiriTakatouEntity || e instanceof GodOfYinyangEntity) {
                targets.add(e);
            }
        }
        for (Entity e : targets) {
            purge(e, false);
        }
        shockwave(48.0D);
    }

    /** [8] OMNICIDE: queues every loaded entity in the dimension, and starts UNMAKING too. */
    private static void omnicide() {
        for (Entity e : level.getAllEntities()) {
            if (isTarget(e)) {
                omnicideQueue.add(e);
            }
        }
        startBlocks(MODE_ERASE);
        shockwave(64.0D);
        level.playSound(null, center.x, center.y, center.z, SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 6.0F, 0.4F);
    }

    private static void drainQueue() {
        for (int i = 0; i < PURGE_PER_TICK && !omnicideQueue.isEmpty(); i++) {
            Entity e = omnicideQueue.remove(omnicideQueue.size() - 1);
            if (isTarget(e)) {
                purge(e, false);
            }
        }
    }

    /** [9] ABSOLUTE INFINITY: charge, then release everything at 256 blocks. */
    private static void absoluteCharge(int t) {
        drawAura(t * 2);
        double progress = t / (double) CHARGE_TICKS;
        ring(ParticleTypes.END_ROD, center.x, center.y + 4.5D, center.z, 40.0D * (1.0D - progress) + 6.0D, 36);
        if (t % 10 == 0) {
            double a = RNG.nextDouble() * Math.PI * 2.0D;
            double d = 20.0D + RNG.nextDouble() * 40.0D;
            strikeBolt(center.x + Math.cos(a) * d, center.y, center.z + Math.sin(a) * d);
        }
        if (t % 8 == 0) {
            level.playSound(null, center.x, center.y, center.z, SoundEvents.BEACON_AMBIENT, SoundSource.HOSTILE,
                    2.0F, 0.4F + (float) progress);
        }
    }

    private static void absoluteRelease() {
        einSof(256.0D);
        predecessor();
        omnicide();
        for (ServerPlayer player : level.players()) {
            if (player.position().distanceToSqr(center) <= 256.0D * 256.0D) {
                player.connection.send(new ClientboundSetTitlesAnimationPacket(10, 60, 30));
                player.connection.send(new ClientboundSetTitleTextPacket(Component.literal("ABSOLUTE INFINITY")));
                player.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal("Nothing remains")));
            }
        }
    }

    public static boolean isEnded() {
        return ended;
    }

    /** Second use of the relic: starts THE END. */
    public static void beginTheEnd() {
        if (ended) {
            say("This world has already ended.");
            return;
        }
        if (!active || endTicks >= 0) {
            return;
        }
        endTicks = 0;
        say("THE END OF WORLD.");
    }

    private static void theEnd() {
        endTicks++;
        if (endTicks == 1) {
            for (ServerPlayer player : level.players()) {
                player.connection.send(new ClientboundSetTitlesAnimationPacket(10, 100, 40));
                player.connection.send(new ClientboundSetTitleTextPacket(Component.literal("THE END OF WORLD")));
                player.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal("Everything is paper")));
            }
            level.playSound(null, center.x, center.y, center.z, SoundEvents.WITHER_DEATH, SoundSource.HOSTILE, 6.0F, 0.5F);
        }
        BlockParticleOption shard = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.STONE.defaultBlockState());
        for (int i = 0; i < 60; i++) {
            double a = RNG.nextDouble() * Math.PI * 2.0D;
            double r = RNG.nextDouble() * END_RADIUS;
            double y = center.y + RNG.nextDouble() * END_RADIUS - END_RADIUS / 2.0D;
            level.sendParticles(shard, center.x + Math.cos(a) * r, y, center.z + Math.sin(a) * r, 3, 0.5D, 0.5D, 0.5D, 0.1D);
        }
        drawAura(endTicks * 3);

        if (endTicks == END_CHARGE) {
            say("Imprisoning everything in the void...");
            for (Entity e : level.getAllEntities()) {
                if (isTarget(e)) {
                    isolateQueue.add(e);
                }
            }
        }
        if (endTicks > END_CHARGE) {
            drainIsolation();
        }
        if (endTicks == END_CHARGE + 20) {
            say("Shattering the world.");
            startBlocks(MODE_ERASE, END_RADIUS);
            voidMode = true;
            broadcast();
        }
        if (endTicks > END_CHARGE + 20) {
            drainQueue();
            drainBlocks();
        }
        if (endTicks > END_CHARGE + 20 && blockMode == MODE_NONE
                && omnicideQueue.isEmpty() && isolateQueue.isEmpty()) {
            finish();
        }
    }

    /** The void prison dimension (data/yinyang/dimension/void_prison.json), or null if it did not load. */
    private static ServerLevel prisonLevel() {
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION,
                new ResourceLocation(YinYangMod.MODID, "void_prison"));
        return level.getServer().getLevel(key);
    }

    /**
     * Moves each queued entity into the void prison with the game's own dimension change.
     * Yogiri and God Of Yinyang are told to forget their watchdog anchors first.
     * If the prison did not load, the entity is erased instead.
     */
    private static void drainIsolation() {
        ServerLevel prison = prisonLevel();
        for (int i = 0; i < PURGE_PER_TICK && !isolateQueue.isEmpty(); i++) {
            Entity e = isolateQueue.remove(isolateQueue.size() - 1);
            if (!isTarget(e)) {
                continue;
            }
            if (prison == null) {
                purge(e, false);
                continue;
            }
            if (e instanceof YogiriTakatouEntity) {
                YogiriTakatouEntity.forget(e);
            }
            if (e instanceof GodOfYinyangEntity) {
                GodOfYinyangEntity.forget(e);
            }
            Entity moved = e.changeDimension(prison);
            if (moved != null) {
                moved.setPos(0.5D, 64.0D, 0.5D);
            }
            if (!e.isRemoved()) {
                purge(e, false);
            }
            if (e.isRemoved()) {
                erasedCount++;
            } else {
                System.out.println("[GOD] could not remove " + e.getClass().getName());
            }
        }
    }

    /** Nothing remains but GOD. GOD stays, eternal, and cannot start THE END again. */
    private static void finish() {
        say("...and then, only GOD remains.");
        ended = true;
        endTicks = -1;
    }

    /** Keeps exactly one boss bar, shown once per player who is in the level. */
    private static void updateBossBar() {
        List<ServerPlayer> online = level.players();
        for (ServerPlayer p : online) {
            BOSS_BAR.addPlayer(p);
        }
        for (ServerPlayer p : new ArrayList<>(BOSS_BAR.getPlayers())) {
            if (!online.contains(p)) {
                BOSS_BAR.removePlayer(p);
            }
        }
    }

    private static void say(String line) {
        if (level == null) {
            return;
        }
        for (ServerPlayer p : level.players()) {
            p.sendSystemMessage(Component.literal("[GOD] " + line));
        }
    }

    /** Walks toward the target and stops 8 blocks away. Far targets are reached by teleport. */
    private static void move(LivingEntity target) {
        Vec3 goal = target.position().add(0.0D, 2.0D, 0.0D);
        double dist = center.distanceTo(goal);
        if (dist > 64.0D && teleportCooldown == 0) {
            double a = RNG.nextDouble() * Math.PI * 2.0D;
            center = goal.add(Math.cos(a) * 10.0D, 0.0D, Math.sin(a) * 10.0D);
            teleportCooldown = 200;
            ring(ParticleTypes.REVERSE_PORTAL, center.x, center.y, center.z, 4.0D, 24);
            level.playSound(null, center.x, center.y, center.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 3.0F, 0.5F);
            return;
        }
        if (dist > 8.0D) {
            double speed = dist > 32.0D ? 0.9D : 0.35D;
            center = center.add(goal.subtract(center).normalize().scale(Math.min(speed, dist - 8.0D)));
        }
    }

    // ---------------------------------------------------------------
    // Cinematic intro (camera and titles only)
    // ---------------------------------------------------------------

    private static void runIntro() {
        if (introTicks == 0) {
            beginIntro();
        }
        drawAura(introTicks);
        if (introTicks % 12 == 0) {
            double a = RNG.nextDouble() * Math.PI * 2.0D;
            double r = 14.0D + RNG.nextDouble() * 30.0D;
            strikeBolt(center.x + Math.cos(a) * r, center.y, center.z + Math.sin(a) * r);
        }
        orbitCamera(introTicks);
        introTicks++;
        if (introTicks >= INTRO_TICKS) {
            endIntro();
        }
    }

    private static void beginIntro() {
        cameraMarker = EntityType.MARKER.create(level);
        if (cameraMarker != null) {
            cameraMarker.moveTo(center.x, center.y + 6.0D, center.z + 22.0D, 0.0F, 0.0F);
            level.addFreshEntity(cameraMarker);
        }
        for (ServerPlayer player : level.players()) {
            if (player.position().distanceToSqr(center) > INTRO_RANGE * INTRO_RANGE) {
                continue;
            }
            if (cameraMarker != null) {
                player.setCamera(cameraMarker);
            }
            player.connection.send(new ClientboundSetTitlesAnimationPacket(30, 120, 50));
            player.connection.send(new ClientboundSetTitleTextPacket(Component.literal("GOD")));
            player.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal("I AM THAT I AM")));
        }
        level.playSound(null, center.x, center.y, center.z, SoundEvents.ENDER_DRAGON_GROWL, SoundSource.HOSTILE, 6.0F, 0.5F);
        level.playSound(null, center.x, center.y, center.z, SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 6.0F, 0.6F);
    }

    private static void orbitCamera(int t) {
        if (cameraMarker == null) {
            return;
        }
        double progress = t / (double) INTRO_TICKS;
        double angle = progress * Math.PI * 2.0D;
        double radius = 22.0D - 8.0D * progress;
        double cx = center.x;
        double cy = center.y + 9.0D;
        double cz = center.z;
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

    private static void endIntro() {
        for (ServerPlayer player : level.players()) {
            player.setCamera(player);
        }
        if (cameraMarker != null) {
            cameraMarker.discard();
            cameraMarker = null;
        }
        introDone = true;
    }

    // ---------------------------------------------------------------
    // Visuals: 3D shapes built from particles
    // ---------------------------------------------------------------

    /** GOD as a white neon figure: head, torso, arms and legs outlined in light, with a halo and wings. */
    private static void drawAura(int t) {
        double cx = center.x;
        double cy = center.y;
        double cz = center.z;
        double spin = t * 0.06D;

        // Head: two rings, one above the other
        for (int ring = 0; ring < 2; ring++) {
            double y = cy + 10.2D + ring * 1.2D;
            for (int i = 0; i < 14; i++) {
                double a = i * Math.PI * 2 / 14;
                neon(cx + Math.cos(a) * 0.9D, y, cz + Math.sin(a) * 0.9D);
            }
        }

        // Torso outline and shoulders
        for (int i = 0; i <= 8; i++) {
            double y = cy + 3.0D + i * 0.8D;
            neon(cx - 1.0D, y, cz);
            neon(cx + 1.0D, y, cz);
        }
        for (int i = 0; i <= 4; i++) {
            double x = -1.0D + i * 0.5D;
            neon(cx + x, cy + 9.5D, cz);
        }

        // Arms
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i <= 6; i++) {
                double f = i / 6.0D;
                neon(cx + side * (1.2D + 0.9D * f), cy + 8.8D - 4.4D * f, cz);
            }
        }

        // Legs
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i <= 6; i++) {
                double f = i / 6.0D;
                neon(cx + side * (0.5D + 0.1D * f), cy + 3.0D - 3.0D * f, cz);
            }
        }

        // Halo: a ring tilted in 3D above the head
        double hy = cy + 17.0D;
        double tilt = 0.45D;
        for (int i = 0; i < 40; i++) {
            double a = i * Math.PI * 2 / 40 + spin;
            double x = Math.cos(a) * 6.0D;
            double y = Math.sin(a) * 6.0D;
            neon(cx + x, hy + y * Math.cos(tilt), cz + y * Math.sin(tilt));
        }

        // Wings
        double flap = Math.sin(t * 0.12D);
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < 12; i++) {
                double v = i / 11.0D;
                double x = cx + side * (2.0D + 9.0D * v);
                double y = cy + 8.0D + 6.0D * Math.sin(Math.PI * v) + flap * 2.0D * v;
                double z = cz - 1.0D - 3.0D * v;
                neon(x, y, z);
            }
        }
    }

    /** One point of light. Two particles, so it reads as bright. */
    private static void neon(double x, double y, double z) {
        level.sendParticles(ParticleTypes.END_ROD, x, y, z, 2, 0.04D, 0.04D, 0.04D, 0.0D);
    }

    private static void ring(ParticleOptions particle, double cx, double cy, double cz, double radius, int count) {
        for (int i = 0; i < count; i++) {
            double a = i * Math.PI * 2 / count;
            level.sendParticles(particle, cx + Math.cos(a) * radius, cy, cz + Math.sin(a) * radius, 1, 0, 0, 0, 0);
        }
    }

    private static void shockwave(double maxRadius) {
        for (double r = 4.0D; r <= maxRadius; r += 6.0D) {
            ring(ParticleTypes.REVERSE_PORTAL, center.x, center.y + 0.2D, center.z, r, 24);
        }
    }

    private static void strikeBolt(double x, double y, double z) {
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt != null) {
            bolt.moveTo(x, y, z);
            bolt.setVisualOnly(true);
            level.addFreshEntity(bolt);
        }
    }
}
