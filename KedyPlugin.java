package com.kedy;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class KedyPlugin extends JavaPlugin implements CommandExecutor, TabCompleter, Listener {

    // Oyuncu boyu ~1.8 blok -> 16 voksel * 0.45 = 7.2 blok (tam 4 katı!)
    private static final float VOXEL_SCALE = 0.45f;
    private static final double ORBIT_RADIUS = 5.5;
    private static final double ORBIT_SPEED = 0.055;

    private final Map<UUID, GiantCat> activeCats = new ConcurrentHashMap<>();
    private BukkitTask animationTask;

    @Override
    public void onEnable() {
        PluginCommand cmd = getCommand("kedy");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }
        getServer().getPluginManager().registerEvents(this, this);

        animationTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            Iterator<Map.Entry<UUID, GiantCat>> it = activeCats.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, GiantCat> entry = it.next();
                Player p = Bukkit.getPlayer(entry.getKey());
                GiantCat cat = entry.getValue();
                if (p == null || !p.isOnline() || !cat.alive) {
                    cat.remove();
                    it.remove();
                    continue;
                }
                cat.tick();
            }
        }, 2L, 2L);

        getLogger().info("KedyPlugin (Spigot 1.21.11) aktif! /kedy ile sarı dev kedini çağırabilirsin.");
    }

    @Override
    public void onDisable() {
        if (animationTask != null) {
            animationTask.cancel();
            animationTask = null;
        }
        for (GiantCat cat : activeCats.values()) {
            cat.remove();
        }
        activeCats.clear();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        GiantCat removed = activeCats.remove(event.getPlayer().getUniqueId());
        if (removed != null) {
            removed.remove();
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(ChatColor.RED + "Bu komutu sadece oyuncular kullanabilir!");
            return true;
        }
        if (!player.hasPermission("kedy.use")) {
            player.sendMessage(ChatColor.RED + "Bu komutu kullanmak için yetkin yok!");
            return true;
        }

        UUID id = player.getUniqueId();
        if (args.length == 0) {
            if (activeCats.containsKey(id)) {
                activeCats.remove(id).remove();
                player.sendMessage(ChatColor.GOLD + "✦ " + ChatColor.YELLOW + "Sarı kedin mırlayarak uzaklaştı...");
            } else {
                activeCats.put(id, new GiantCat(player));
                player.sendMessage(ChatColor.GOLD + "✦ " + ChatColor.YELLOW + "Miyav! " + ChatColor.WHITE + "Sarı renk geçişli dev kedin geldi!");
            }
            return true;
        }

        String sub = args[0].toLowerCase();
        switch (sub) {
            case "gel", "spawn", "ac", "aç" -> {
                GiantCat old = activeCats.remove(id);
                if (old != null) old.remove();
                activeCats.put(id, new GiantCat(player));
                player.sendMessage(ChatColor.GOLD + "✦ " + ChatColor.YELLOW + "Miyav! " + ChatColor.WHITE + "Dev kedin etrafında cilveli cilveli dolaşıyor!");
            }
            case "git", "sil", "kapat", "remove" -> {
                GiantCat old = activeCats.remove(id);
                if (old != null) {
                    old.remove();
                    player.sendMessage(ChatColor.GOLD + "✦ " + ChatColor.YELLOW + "Kedin şimdilik gitti, tekrar çağırmak için /kedy");
                } else {
                    player.sendMessage(ChatColor.YELLOW + "Zaten aktif bir kedin yok!");
                }
            }
            default -> player.sendMessage(ChatColor.YELLOW + "Kullanım: " + ChatColor.WHITE + "/kedy [gel|git]");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return Arrays.asList("gel", "git");
        }
        return List.of();
    }

    private enum CatPart {
        BODY, HEAD, LEG_FL, LEG_FR, LEG_BL, LEG_BR, TAIL_1, TAIL_2, TAIL_3, TAIL_4, TAIL_5
    }

    private enum Pose {
        ORBIT, WINK_POSE, SPIN, POUNCE
    }

    private static class CatVoxel {
        final float x, y, z;
        final Material mat;
        final CatPart part;
        BlockDisplay display;

        CatVoxel(float x, float y, float z, Material mat, CatPart part) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.mat = mat;
            this.part = part;
        }
    }

    private static class GiantCat {
        final Player owner;
        final List<CatVoxel> voxels = new ArrayList<>();
        final Map<CatPart, Vector3f> pivots = new EnumMap<>(CatPart.class);
        final Map<CatPart, Quaternionf> rots = new EnumMap<>(CatPart.class);

        double angle = 0.0;
        int ticks = 0;
        Pose pose = Pose.ORBIT;
        int poseTicks = 0;
        int poseDuration = 90;
        double spinAccumulated = 0.0;
        Location root;
        float yaw = 0.0f;
        boolean alive = true;

        GiantCat(Player owner) {
            this.owner = owner;
            initPivots();
            buildModel();
            spawn();
        }

        private void initPivots() {
            pivots.put(CatPart.BODY, new Vector3f(0f, 6.0f, 0f));
            pivots.put(CatPart.HEAD, new Vector3f(0f, 9.0f, 3.8f));
            pivots.put(CatPart.LEG_FL, new Vector3f(-1.8f, 4.0f, 3.0f));
            pivots.put(CatPart.LEG_FR, new Vector3f(1.8f, 4.0f, 3.0f));
            pivots.put(CatPart.LEG_BL, new Vector3f(-1.8f, 4.0f, -3.0f));
            pivots.put(CatPart.LEG_BR, new Vector3f(1.8f, 4.0f, -3.0f));
            pivots.put(CatPart.TAIL_1, new Vector3f(0f, 7.0f, -4.5f));
            pivots.put(CatPart.TAIL_2, new Vector3f(0f, 8.0f, -5.3f));
            pivots.put(CatPart.TAIL_3, new Vector3f(0f, 9.0f, -5.9f));
            pivots.put(CatPart.TAIL_4, new Vector3f(0f, 10.0f, -6.2f));
            pivots.put(CatPart.TAIL_5, new Vector3f(0f, 11.0f, -6.1f));
            for (CatPart p : CatPart.values()) {
                rots.put(p, new Quaternionf());
            }
        }

        private void buildModel() {
            addLeg(-2.0f, 3.0f, CatPart.LEG_FL);
            addLeg(2.0f, 3.0f, CatPart.LEG_FR);
            addLeg(-2.0f, -3.0f, CatPart.LEG_BL);
            addLeg(2.0f, -3.0f, CatPart.LEG_BR);

            for (int xi = -2; xi <= 2; xi++) {
                for (int yi = 0; yi < 5; yi++) {
                    float y = 4.5f + yi;
                    for (int zi = -4; zi <= 4; zi++) {
                        if (Math.abs(xi) == 2 && (yi == 0 || yi == 4) && Math.abs(zi) == 4) continue;
                        if (Math.abs(xi) != 2 && yi != 0 && yi != 4 && Math.abs(zi) != 4) continue;
                        voxels.add(new CatVoxel(xi, y, zi, bodyGrad(yi, zi), CatPart.BODY));
                    }
                }
            }

            voxels.add(new CatVoxel(-1f, 8.2f, 4.2f, Material.PINK_CONCRETE, CatPart.BODY));
            voxels.add(new CatVoxel(0f, 8.1f, 4.35f, Material.GOLD_BLOCK, CatPart.BODY));
            voxels.add(new CatVoxel(1f, 8.2f, 4.2f, Material.PINK_CONCRETE, CatPart.BODY));

            for (int xi = -3; xi <= 3; xi++) {
                for (int yi = 0; yi < 5; yi++) {
                    float y = 9.5f + yi;
                    for (int zi = 3; zi <= 7; zi++) {
                        if (Math.abs(xi) == 3 && (yi == 0 || yi == 4) && (zi == 3 || zi == 7)) continue;
                        if (Math.abs(xi) != 3 && yi != 0 && yi != 4 && zi != 3 && zi != 7) continue;
                        voxels.add(new CatVoxel(xi, y, zi, headGrad(xi, yi, zi), CatPart.HEAD));
                    }
                }
            }

            voxels.add(new CatVoxel(-1.55f, 11.7f, 7.12f, Material.BLACK_CONCRETE, CatPart.HEAD));
            voxels.add(new CatVoxel(-1.85f, 12.05f, 7.18f, Material.WHITE_CONCRETE, CatPart.HEAD));
            voxels.add(new CatVoxel(1.55f, 11.7f, 7.12f, Material.BLACK_CONCRETE, CatPart.HEAD));
            voxels.add(new CatVoxel(1.25f, 12.05f, 7.18f, Material.WHITE_CONCRETE, CatPart.HEAD));
            voxels.add(new CatVoxel(0f, 10.9f, 7.22f, Material.PINK_CONCRETE, CatPart.HEAD));
            voxels.add(new CatVoxel(-2.45f, 10.75f, 7.12f, Material.PINK_WOOL, CatPart.HEAD));
            voxels.add(new CatVoxel(2.45f, 10.75f, 7.12f, Material.PINK_WOOL, CatPart.HEAD));
            voxels.add(new CatVoxel(-0.7f, 10.15f, 7.15f, Material.END_STONE, CatPart.HEAD));
            voxels.add(new CatVoxel(0.7f, 10.15f, 7.15f, Material.END_STONE, CatPart.HEAD));

            voxels.add(new CatVoxel(-2.2f, 14.5f, 4.8f, Material.YELLOW_CONCRETE, CatPart.HEAD));
            voxels.add(new CatVoxel(-1.5f, 14.5f, 4.8f, Material.PINK_CONCRETE, CatPart.HEAD));
            voxels.add(new CatVoxel(-2.0f, 15.5f, 4.8f, Material.HONEYCOMB_BLOCK, CatPart.HEAD));
            voxels.add(new CatVoxel(2.2f, 14.5f, 4.8f, Material.YELLOW_CONCRETE, CatPart.HEAD));
            voxels.add(new CatVoxel(1.5f, 14.5f, 4.8f, Material.PINK_CONCRETE, CatPart.HEAD));
            voxels.add(new CatVoxel(2.0f, 15.5f, 4.8f, Material.HONEYCOMB_BLOCK, CatPart.HEAD));

            voxels.add(new CatVoxel(0f, 7.0f, -4.8f, Material.YELLOW_CONCRETE, CatPart.TAIL_1));
            voxels.add(new CatVoxel(0f, 8.0f, -5.5f, Material.YELLOW_TERRACOTTA, CatPart.TAIL_2));
            voxels.add(new CatVoxel(0f, 9.0f, -6.1f, Material.GOLD_BLOCK, CatPart.TAIL_3));
            voxels.add(new CatVoxel(0f, 10.0f, -6.3f, Material.HONEYCOMB_BLOCK, CatPart.TAIL_4));
            voxels.add(new CatVoxel(0f, 11.0f, -6.1f, Material.OCHRE_FROGLIGHT, CatPart.TAIL_5));
        }

        private void addLeg(float cx, float cz, CatPart part) {
            for (int yi = 0; yi < 4; yi++) {
                float y = 0.5f + yi;
                Material m = switch (yi) {
                    case 0 -> Material.END_STONE;
                    case 1 -> Material.HONEYCOMB_BLOCK;
                    case 2 -> Material.YELLOW_TERRACOTTA;
                    default -> Material.YELLOW_CONCRETE;
                };
                voxels.add(new CatVoxel(cx - 0.35f, y, cz - 0.35f, m, part));
                voxels.add(new CatVoxel(cx + 0.35f, y, cz + 0.35f, m, part));
            }
        }

        private Material bodyGrad(int yi, int zi) {
            if (yi == 4 && (zi == -2 || zi == 1)) return Material.HONEYCOMB_BLOCK;
            float t = (yi / 4.0f) * 0.65f + ((zi + 4) / 8.0f) * 0.35f;
            if (t < 0.22f) return Material.GOLD_BLOCK;
            if (t < 0.42f) return Material.YELLOW_TERRACOTTA;
            if (t < 0.65f) return Material.YELLOW_CONCRETE;
            if (t < 0.82f) return Material.YELLOW_WOOL;
            return Material.STRIPPED_BAMBOO_BLOCK;
        }

        private Material headGrad(int xi, int yi, int zi) {
            if (zi == 7 && yi == 3 && Math.abs(xi) <= 1) return Material.OCHRE_FROGLIGHT;
            float t = (yi / 4.0f) * 0.7f + ((zi - 3) / 4.0f) * 0.3f;
            if (t < 0.25f) return Material.YELLOW_CONCRETE;
            if (t < 0.50f) return Material.YELLOW_WOOL;
            if (t < 0.72f) return Material.STRIPPED_BAMBOO_BLOCK;
            if (t < 0.88f) return Material.SMOOTH_SANDSTONE;
            return Material.END_STONE;
        }

        private void spawn() {
            Location pLoc = owner.getLocation();
            World world = pLoc.getWorld();
            if (world == null) return;

            root = pLoc.clone().add(ORBIT_RADIUS, 0.0, 0.0);
            root.setYaw(0f);
            root.setPitch(0f);

            for (CatVoxel v : voxels) {
                v.display = world.spawn(root, BlockDisplay.class, bd -> {
                    bd.setBlock(v.mat.createBlockData());
                    bd.setPersistent(false);
                    bd.setShadowRadius(0.0f);
                    bd.setShadowStrength(0.0f);
                    bd.setBrightness(new Display.Brightness(15, 15));
                    bd.setTeleportDuration(2);
                    bd.setInterpolationDuration(2);
                    bd.setInterpolationDelay(0);
                    bd.setViewRange(1.5f);
                });
            }

            world.playSound(root, Sound.ENTITY_CAT_PURREOW, 1.0f, 1.05f);
            world.spawnParticle(Particle.HEART, root.clone().add(0, 4.5, 0), 8, 1.8, 1.2, 1.8, 0.05);
            world.spawnParticle(Particle.WAX_ON, root.clone().add(0, 3.0, 0), 20, 2.0, 2.0, 2.0, 0.1);
        }

        void tick() {
            if (!alive || !owner.isOnline()) return;
            Location pLoc = owner.getLocation();
            World world = pLoc.getWorld();
            if (world == null || root == null || !world.equals(root.getWorld())) {
                if (world != null) {
                    remove();
                    alive = true;
                    spawn();
                }
                return;
            }

            ticks += 2;
            poseTicks += 2;
            if (poseTicks >= poseDuration) switchPose(world);

            double time = ticks * 0.16;
            double dynamicRadius = ORBIT_RADIUS + Math.sin(time * 0.55) * 0.7;
            double bobY = 0.0;
            float bodyPitch = 0f, bodyRoll = 0f, headYaw = 0f, headPitch = 0f, headRoll = 0f, legSwing = 0f;
            float tailSpeed = 1.6f, tailAmp = 0.35f;

            switch (pose) {
                case ORBIT -> {
                    angle += ORBIT_SPEED * 2.0;
                    bobY = Math.abs(Math.sin(time * 1.4)) * 0.65;
                    legSwing = (float) Math.sin(time * 1.4) * 0.48f;
                    bodyPitch = (float) Math.sin(time * 1.4) * 0.06f;
                    bodyRoll = (float) Math.sin(time * 0.7) * 0.07f;
                    headRoll = (float) Math.sin(time * 0.8) * 0.24f;
                    headPitch = (float) Math.sin(time * 0.6) * 0.08f;
                    headYaw = (float) Math.sin(time * 0.5) * 0.25f;
                }
                case WINK_POSE -> {
                    bobY = Math.sin(time * 1.2) * 0.18;
                    headRoll = 0.36f * (float) Math.sin(poseTicks * 0.12);
                    headPitch = -0.10f;
                    tailSpeed = 3.2f;
                    tailAmp = 0.52f;
                    if (poseTicks % 10 == 0) {
                        world.spawnParticle(Particle.HEART, root.clone().add(0, 6.2, 0), 3, 1.2, 0.7, 1.2, 0.02);
                    }
                }
                case SPIN -> {
                    spinAccumulated += 0.32;
                    bobY = Math.abs(Math.sin(poseTicks * 0.22)) * 1.15;
                    legSwing = (float) Math.sin(poseTicks * 0.4) * 0.35f;
                    tailSpeed = 3.5f;
                    tailAmp = 0.55f;
                    headRoll = 0.22f;
                    if (poseTicks % 6 == 0) {
                        world.spawnParticle(Particle.WAX_ON, root.clone().add(0, 3.0, 0), 6, 1.8, 1.5, 1.8, 0.05);
                    }
                }
                case POUNCE -> {
                    float phase = (float) poseTicks / poseDuration;
                    if (phase < 0.35f) {
                        bobY = -0.35 * (phase / 0.35f);
                        bodyPitch = 0.18f * (phase / 0.35f);
                        headPitch = -0.18f;
                        tailSpeed = 4.0f;
                        tailAmp = 0.48f;
                    } else if (phase < 0.70f) {
                        float jt = (phase - 0.35f) / 0.35f;
                        bobY = Math.sin(jt * Math.PI) * 1.45;
                        dynamicRadius = ORBIT_RADIUS - Math.sin(jt * Math.PI) * 1.3;
                        bodyPitch = (float) (-0.12 * Math.sin(jt * Math.PI));
                        legSwing = 0.55f;
                    } else {
                        bobY = Math.abs(Math.sin(time * 1.5)) * 0.25;
                    }
                }
            }

            double tx = pLoc.getX() + Math.cos(angle) * dynamicRadius;
            double tz = pLoc.getZ() + Math.sin(angle) * dynamicRadius;
            root.setX(tx);
            root.setY(pLoc.getY() + bobY);
            root.setZ(tz);
            root.setYaw(0f);
            root.setPitch(0f);

            float lookYaw = (float) Math.atan2(pLoc.getX() - tx, pLoc.getZ() - tz);
            if (pose == Pose.ORBIT) {
                float tangent = (float) Math.atan2(-Math.sin(angle), Math.cos(angle));
                yaw = lerpAngle(tangent, lookYaw, 0.58f);
            } else if (pose == Pose.SPIN) {
                yaw = lookYaw + (float) spinAccumulated;
            } else {
                yaw = lookYaw;
            }

            Quaternionf rootRot = new Quaternionf().rotateY(yaw).rotateX(bodyPitch).rotateZ(bodyRoll);
            rots.get(CatPart.BODY).identity();
            rots.get(CatPart.HEAD).identity().rotateY(headYaw).rotateZ(headRoll).rotateX(headPitch);
            rots.get(CatPart.LEG_FL).identity().rotateX(legSwing);
            rots.get(CatPart.LEG_BR).identity().rotateX(legSwing);
            rots.get(CatPart.LEG_FR).identity().rotateX(-legSwing);
            rots.get(CatPart.LEG_BL).identity().rotateX(-legSwing);

            float tb = (float) (time * tailSpeed);
            rots.get(CatPart.TAIL_1).identity().rotateZ((float) Math.sin(tb) * tailAmp * 0.6f);
            rots.get(CatPart.TAIL_2).identity().rotateZ((float) Math.sin(tb - 0.55f) * tailAmp * 0.85f);
            rots.get(CatPart.TAIL_3).identity().rotateZ((float) Math.sin(tb - 1.1f) * tailAmp * 1.05f);
            rots.get(CatPart.TAIL_4).identity().rotateZ((float) Math.sin(tb - 1.65f) * tailAmp * 1.25f);
            rots.get(CatPart.TAIL_5).identity().rotateZ((float) Math.sin(tb - 2.2f) * tailAmp * 1.45f);

            Vector3f scaleVec = new Vector3f(VOXEL_SCALE, VOXEL_SCALE, VOXEL_SCALE);
            Vector3f half = new Vector3f(0.5f * VOXEL_SCALE, 0.5f * VOXEL_SCALE, 0.5f * VOXEL_SCALE);
            Quaternionf id = new Quaternionf();

            for (CatVoxel v : voxels) {
                if (v.display == null || v.display.isDead()) continue;
                v.display.teleport(root);

                Vector3f pivot = new Vector3f(pivots.get(v.part)).mul(VOXEL_SCALE);
                Quaternionf pr = rots.get(v.part);
                Vector3f rel = new Vector3f(v.x * VOXEL_SCALE, v.y * VOXEL_SCALE, v.z * VOXEL_SCALE).sub(pivot);
                pr.transform(rel);
                rel.add(pivot);
                rootRot.transform(rel);

                Quaternionf finalRot = new Quaternionf(rootRot).mul(pr);
                Vector3f rotHalf = new Vector3f(half);
                finalRot.transform(rotHalf);

                v.display.setInterpolationDelay(0);
                v.display.setTransformation(new Transformation(rel.sub(rotHalf), finalRot, scaleVec, id));
            }

            if (ticks % 16 == 0) {
                world.spawnParticle(Particle.END_ROD, root.clone().add(
                        (Math.random() - 0.5) * 3.0, 2.0 + Math.random() * 4.5, (Math.random() - 0.5) * 3.0
                ), 1, 0.1, 0.1, 0.1, 0.01);
            }
            if (ticks % 140 == 0) {
                world.playSound(root, Sound.ENTITY_CAT_PURR, 0.7f, 1.15f);
            }
        }

        private void switchPose(World world) {
            poseTicks = 0;
            spinAccumulated = 0.0;
            if (pose != Pose.ORBIT) {
                pose = Pose.ORBIT;
                poseDuration = 80 + (int) (Math.random() * 60);
                return;
            }
            double r = Math.random();
            if (r < 0.40) {
                pose = Pose.WINK_POSE;
                poseDuration = 46;
                world.playSound(root, Sound.ENTITY_CAT_AMBIENT, 0.85f, 1.25f);
            } else if (r < 0.72) {
                pose = Pose.SPIN;
                poseDuration = 40;
                world.playSound(root, Sound.ENTITY_CAT_PURREOW, 0.9f, 1.3f);
            } else {
                pose = Pose.POUNCE;
                poseDuration = 50;
                world.spawnParticle(Particle.HEART, root.clone().add(0, 5.0, 0), 4, 1.0, 0.6, 1.0, 0.02);
            }
        }

        private float lerpAngle(float a, float b, float t) {
            float d = b - a;
            while (d < -Math.PI) d += (float) (2.0 * Math.PI);
            while (d > Math.PI) d -= (float) (2.0 * Math.PI);
            return a + d * t;
        }

        void remove() {
            alive = false;
            for (CatVoxel v : voxels) {
                if (v.display != null && !v.display.isDead()) {
                    v.display.remove();
                }
                v.display = null;
            }
        }
    }
}
