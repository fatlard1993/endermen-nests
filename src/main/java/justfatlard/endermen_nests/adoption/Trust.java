package justfatlard.endermen_nests.adoption;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * One player's standing with one nest. It grows by the day: blocks dealt count only so far each day,
 * and past {@link Tier#KNOWN} it takes days lived nearby as well, which no block buys.
 */
final class Trust {

	/** The trust each tier takes. It stops growing at family's, so a robbery always costs a family its place. */
	static final int KNOWN = 6;
	static final int NEIGHBOUR = 16;
	static final int FAMILY = 36;
	/** The days lived nearby the upper two take. */
	static final int NEIGHBOUR_DAYS = 3;
	static final int FAMILY_DAYS = 8;

	static final int PLAIN = 1;
	static final int COVETED = 2;
	/** The most a day's plain blocks can earn, and the most a day's dealing of any kind can. */
	static final int PLAIN_A_DAY = 2;
	static final int A_DAY = 4;
	/** The coveted blocks a day a nest pays its best for; the rest it wants no more than any other. */
	static final int COVETED_A_DAY = 8;
	/** Ticks near the nest in one day for it to count as a day lived there: half of it. */
	static final int LIVED = 12000;

	static final int ROBBERY = 12;
	/** One of its grown endermen: half of all the trust there is, so the second leaves none. */
	static final int KILLING = 18;
	/** Ticks one robbery lasts: every barrel touched in it is the same one. */
	static final int ROBBERY_LASTS = 1200;

	private int points;
	private int days;
	private long day;
	private int plainToday;
	private int today;
	private int covetedToday;
	private int nearToday;
	private long robbedUntil;

	static final Codec<Trust> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.INT.optionalFieldOf("points", 0).forGetter(t -> t.points),
		Codec.INT.optionalFieldOf("days", 0).forGetter(t -> t.days),
		Codec.LONG.optionalFieldOf("day", 0L).forGetter(t -> t.day),
		Codec.INT.optionalFieldOf("plain_today", 0).forGetter(t -> t.plainToday),
		Codec.INT.optionalFieldOf("today", 0).forGetter(t -> t.today),
		Codec.INT.optionalFieldOf("near_today", 0).forGetter(t -> t.nearToday),
		Codec.LONG.optionalFieldOf("robbed_until", 0L).forGetter(t -> t.robbedUntil),
		Codec.INT.optionalFieldOf("coveted_today", 0).forGetter(t -> t.covetedToday)
	).apply(i, Trust::new));

	Trust() {}

	/** As one who has just come to {@code tier}. */
	static Trust at(Tier tier) {
		int points = switch (tier) {
			case STRANGER -> 0;
			case KNOWN -> KNOWN;
			case NEIGHBOUR -> NEIGHBOUR;
			case FAMILY -> FAMILY;
		};
		int days = switch (tier) {
			case STRANGER, KNOWN -> 0;
			case NEIGHBOUR -> NEIGHBOUR_DAYS;
			case FAMILY -> FAMILY_DAYS;
		};
		return new Trust(points, days, 0, 0, 0, 0, 0, 0);
	}

	private Trust(int points, int days, long day, int plainToday, int today, int nearToday, long robbedUntil, int covetedToday) {
		this.points = points;
		this.days = days;
		this.day = day;
		this.plainToday = plainToday;
		this.today = today;
		this.nearToday = nearToday;
		this.robbedUntil = robbedUntil;
		this.covetedToday = covetedToday;
	}

	Tier tier() {
		if (points >= FAMILY && days >= FAMILY_DAYS) return Tier.FAMILY;
		if (points >= NEIGHBOUR && days >= NEIGHBOUR_DAYS) return Tier.NEIGHBOUR;
		return points >= KNOWN ? Tier.KNOWN : Tier.STRANGER;
	}

	private void turnTo(long day) {
		if (day == this.day) return;
		this.day = day;
		plainToday = 0;
		today = 0;
		covetedToday = 0;
		nearToday = 0;
	}

	/** @return whether the block is worth the coveted price */
	boolean dealt(boolean coveted, long day) {
		turnTo(day);
		int earned = coveted ? COVETED : Math.min(PLAIN, PLAIN_A_DAY - plainToday);
		earned = Math.min(earned, A_DAY - today);
		if (!coveted) plainToday += earned;
		today += earned;
		points = Math.min(FAMILY, points + earned);
		return coveted && covetedToday++ < COVETED_A_DAY;
	}

	void near(int ticks, long day) {
		turnTo(day);
		boolean counted = nearToday >= LIVED;
		nearToday += ticks;
		if (!counted && nearToday >= LIVED) days++;
	}

	void robbed(long now) {
		if (now < robbedUntil) return;
		robbedUntil = now + ROBBERY_LASTS;
		points = Math.max(0, points - ROBBERY);
	}

	void killed() {
		points = Math.max(0, points - KILLING);
	}
}
