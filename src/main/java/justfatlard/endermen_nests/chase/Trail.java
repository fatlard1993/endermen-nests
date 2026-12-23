package justfatlard.endermen_nests.chase;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.TrailParticleOption;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * What there is to follow. Each player's trail starts at their own feet and runs along the ground
 * toward the enderman, so nobody has to find it, and is laid where they can see it: over the brow of
 * a hill, and round the trunk in front of them. Over the enderman a column stands clear of the trees,
 * and it can be heard from farther than an enderman is.
 *
 * <p>All of it is vanilla's particles, sent past the usual 32 blocks and whatever a client's particle
 * setting is. No mote is put where looking at it would be looking the enderman in the eye.
 */
public final class Trail {

	private Trail() {}

	/** Ticks between one pulse of the trail and the next, and between one call and the next. */
	static final int EVERY = 10;
	static final int CALL = 80;
	/** How far in front of somebody their trail begins, how far it runs, and how far apart its motes are. */
	private static final double FIRST = 2.5;
	private static final double LAST = 26;
	private static final double APART = 1.5;
	/** How far short of the enderman it stops, so its end leads nobody's eyes up to it. */
	private static final double SHORT = 2;
	/** Where a mote goes instead when something is in the way of it: up, and to either side. */
	private static final double[][] ASIDE = {{0.8, 0}, {1.6, 0}, {0, 1.2}, {0, -1.2}, {2.5, 0}, {0.8, 2.2}, {0.8, -2.2},
		{3.5, 0}, {2, 3.5}, {2, -3.5}, {5, 0}, {5, 3}, {5, -3}, {7, 0}, {9, 0}};
	/** How high over the ground: over grass and ferns, under anybody's line to an enderman's eyes. */
	private static final double KNEE = 0.8;
	/** Farther than this over or under the ground, somebody is not walking on it, and the trail goes straight. */
	private static final int OFF_THE_GROUND = 6;
	/** Three motes to a step, so it is a path and not a thread. */
	private static final double[][] SPREAD = {{0, 0, 0}, {0.3, 0.25, -0.3}, {-0.3, 0.4, 0.3}};
	private static final int COLUMN = 12;
	private static final double SEEN = 160;
	private static final int PURPLE = 0xE079FA;
	/** Times an ordinary sound's reach of 16 blocks. */
	private static final float CARRIES = 3.0F;

	/**
	 * Somebody's own trail to an enderman: a way they can walk, or straight along the ground if there
	 * is none, each mote that is hidden from them moved to where it is not.
	 */
	public static List<Vec3> path(ServerLevel level, Player player, Enderman self) {
		List<Vec3> walk = walk(player, self);
		return seen(level, player, self, walk != null ? walk : path(level, player.position(), self.position()));
	}

	/** And one on past where the enderman can go. */
	public static List<Vec3> path(ServerLevel level, Player player, Enderman self, BlockPos to) {
		return seen(level, player, self, path(level, player.position(), Vec3.atBottomCenterOf(to.atY(player.getBlockY()))));
	}

	/**
	 * The way round trunks, thickets and drops, as the enderman would walk it to the player, turned
	 * about. It is taller than they are, so wherever it fits they do.
	 */
	private static @Nullable List<Vec3> walk(Player player, Enderman self) {
		Path found = self.getNavigation().createPath(player, 1);
		if (found == null || !found.canReach()) return null;
		List<Vec3> path = new ArrayList<>();
		Vec3 last = player.position();
		double along = 0;
		for (int i = found.getNodeCount() - 1; i >= 0 && along < LAST; i--) {
			Vec3 at = Vec3.atBottomCenterOf(found.getNodePos(i));
			if (at.distanceTo(player.position()) < FIRST || at.distanceTo(last) < APART) continue;
			if (at.distanceTo(self.position()) < SHORT) break;
			along += at.distanceTo(last);
			last = at;
			path.add(at.add(0, KNEE, 0));
		}
		return path;
	}

	/** Every mote moved to where it can be seen and safely looked at, or left out if there is only the enderman's face to put it over. */
	private static List<Vec3> seen(ServerLevel level, Player player, Enderman self, List<Vec3> path) {
		List<Vec3> seen = new ArrayList<>();
		for (int i = 0; i < path.size(); i++) {
			Vec3 at = path.get(i);
			Vec3 way = at.subtract(i == 0 ? player.position() : path.get(i - 1)).multiply(1, 0, 1).normalize();
			boolean safe = !meetsItsEyes(player, self, at);
			if (!safe || !inSight(level, player, at)) {
				for (double[] aside : ASIDE) {
					Vec3 moved = at.add(-way.z * aside[1], aside[0], way.x * aside[1]);
					if (meetsItsEyes(player, self, moved) || !inSight(level, player, moved)) continue;
					at = moved;
					safe = true;
					break;
				}
			}
			if (safe) seen.add(at);
		}
		return seen;
	}

	/** Whether looking at a spot is looking the enderman in the eye, or within half a block of it: they are walking, and so is the mote. */
	private static boolean meetsItsEyes(Player player, Enderman self, Vec3 at) {
		Vec3 eyes = self.getEyePosition().subtract(player.getEyePosition());
		Vec3 look = at.subtract(player.getEyePosition()).normalize();
		double along = eyes.dot(look);
		// Vanilla's own: the look within 0.025 over the distance of straight at it, which is this far to a side.
		return along > 0 && eyes.subtract(look.scale(along)).length() < Math.sqrt(0.05 * eyes.length()) + 0.5;
	}

	public static boolean inSight(ServerLevel level, Player player, Vec3 at) {
		return Ground.loaded(level, floor(at.x), floor(at.z)) && level.clip(new ClipContext(player.getEyePosition(), at,
			ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player)).getType() == HitResult.Type.MISS;
	}

	/** The motes of a trail from one place to another, each a step on from the last. */
	public static List<Vec3> path(ServerLevel level, Vec3 from, Vec3 to) {
		Vec3 way = to.subtract(from);
		double length = Math.min(LAST, way.horizontalDistance() - SHORT);
		boolean walking = Ground.loaded(level, floor(from.x), floor(from.z))
			&& Math.abs(from.y - Ground.height(level, floor(from.x), floor(from.z))) <= OFF_THE_GROUND;
		List<Vec3> path = new ArrayList<>();
		for (double along = FIRST; along <= length; along += APART) {
			Vec3 at = from.add(way.scale(along / way.horizontalDistance()));
			if (walking) {
				if (!Ground.loaded(level, floor(at.x), floor(at.z))) break;
				at = new Vec3(at.x, Ground.height(level, floor(at.x), floor(at.z)) + KNEE, at.z);
			} else {
				at = at.add(0, KNEE, 0);
			}
			path.add(at);
		}
		return path;
	}

	private static int floor(double at) {
		return (int) Math.floor(at);
	}

	/** Motes running along a path, each on to the place of the one after next. */
	private static List<Packet<? super ClientGamePacketListener>> flow(List<Vec3> path, int ticks) {
		List<Packet<? super ClientGamePacketListener>> motes = new ArrayList<>();
		for (int i = 0; i + 1 < path.size(); i++) {
			Vec3 on = path.get(Math.min(i + 2, path.size() - 1));
			for (double[] spread : SPREAD) {
				motes.add(mote(new TrailParticleOption(on.add(spread[0], spread[1], spread[2]), PURPLE, ticks), path.get(i).add(spread[0], spread[1], spread[2])));
			}
		}
		return motes;
	}

	private static Packet<? super ClientGamePacketListener> mote(ParticleOptions particle, Vec3 at) {
		return new ClientboundLevelParticlesPacket(particle, true, true, at.x, at.y, at.z, 0F, 0F, 0F, 0F, 1);
	}

	/** In bundles: a packet to a mote is what makes many particles dear. */
	private static void send(ServerPlayer player, List<Packet<? super ClientGamePacketListener>> motes) {
		if (!motes.isEmpty()) player.connection.send(new ClientboundBundlePacket(motes));
	}

	/** One pulse of somebody's own trail. */
	static void show(ServerPlayer player, List<Vec3> path) {
		send(player, flow(path, 20));
	}

	/** A column over the enderman, from clear of its head and of any trees, rising. */
	static void beacon(ServerLevel level, Enderman self) {
		double foot = Math.max(self.getY() + 5, Ground.top(level, self.getBlockX(), self.getBlockZ()) + 1);
		List<Packet<? super ClientGamePacketListener>> motes = new ArrayList<>();
		for (int up = 0; up < COLUMN; up += 2) {
			motes.add(mote(new TrailParticleOption(new Vec3(self.getX(), foot + up + 4, self.getZ()), PURPLE, 20), new Vec3(self.getX(), foot + up, self.getZ())));
		}
		for (ServerPlayer player : level.players()) if (self.closerThan(player, SEEN)) send(player, motes);
	}

	/** The way it just went, for everybody who saw it go, and a sound from where it is now. */
	static void hopped(ServerLevel level, Enderman self, Vec3 left) {
		List<Packet<? super ClientGamePacketListener>> motes = flow(path(level, left, self.position()), 40);
		for (ServerPlayer player : level.players()) if (self.closerThan(player, SEEN)) send(player, motes);
		self.playSound(SoundEvents.ENDERMAN_TELEPORT, CARRIES, 0.8F);
	}

	static void call(Enderman self) {
		self.playSound(SoundEvents.ENDERMAN_AMBIENT, CARRIES, 1.2F);
	}

	/** The eye on its way into the ground: motes winding down into one block, and the block crumbling. */
	static void sinking(ServerLevel level, BlockPos at, int ticks) {
		double x = at.getX() + 0.5, y = at.getY(), z = at.getZ() + 0.5;
		if (ticks % 2 == 0) {
			double turn = ticks * 0.35;
			for (int arm = 0; arm < 3; arm++) {
				double a = turn + arm * Math.PI * 2 / 3;
				level.sendParticles(new TrailParticleOption(new Vec3(x, y, z), PURPLE, 25), true, true,
					x + Math.cos(a) * 1.8, y + 4.5, z + Math.sin(a) * 1.8, 1, 0, 0, 0, 0);
			}
		}
		if (ticks % 5 == 0) {
			BlockState ground = level.getBlockState(at.below());
			if (!ground.isAir()) level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground), x, y + 0.1, z, 8, 0.25, 0.05, 0.25, 0.05);
		}
		if (ticks % 30 == 1) {
			level.playSound(null, at, SoundEvents.END_PORTAL_FRAME_FILL, SoundSource.HOSTILE, 1.0F, 0.6F + ticks / 30 * 0.15F);
		}
	}

	/** Gone, and answered from below. */
	static void sunk(ServerLevel level, BlockPos at) {
		level.levelEvent(2003, at, 0);
		level.playSound(null, at, SoundEvents.ENDER_EYE_DEATH, SoundSource.HOSTILE, 1.0F, 1.0F);
		level.playSound(null, at, SoundEvents.END_PORTAL_SPAWN, SoundSource.HOSTILE, 0.5F, 0.6F);
		level.sendParticles(ParticleTypes.REVERSE_PORTAL, true, true, at.getX() + 0.5, at.getY() + 1.5, at.getZ() + 0.5, 120, 0.2, 1.5, 0.2, 0.02);
	}
}
