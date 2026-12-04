/**
 * Deleting an account (Google Play requires it; the privacy policy promises it). What happens to the household the
 * account belongs to is decided here, apart from the database calls, so it is tested on its own.
 */

export interface Departure {
  /** The last member leaves: the whole household goes with them. */
  deleteHousehold: boolean;
  /** The members left, when the household stays. */
  members: string[];
  /** The owner after the departure: the next member takes over from an owner who leaves. */
  ownerId: string | null;
}

/** [uid] leaves a household of [members] owned by [ownerId] (the first member when none is recorded). */
export function planDeparture(members: string[], ownerId: string | undefined, uid: string): Departure {
  const rest = members.filter((m) => m !== uid);
  if (rest.length === 0) return { deleteHousehold: true, members: [], ownerId: null };
  const owner = ownerId ?? members[0];
  return { deleteHousehold: false, members: rest, ownerId: owner === uid ? rest[0] : owner };
}
