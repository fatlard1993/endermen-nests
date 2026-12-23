package justfatlard.endermen_nests.adoption;

/** What a nest makes of a player, the least first. Never said in words: how it throws an anchor back says it. */
public enum Tier {
	STRANGER, KNOWN, NEIGHBOUR, FAMILY;

	public boolean atLeast(Tier other) {
		return compareTo(other) >= 0;
	}
}
