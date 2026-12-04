import { describe, expect, it } from "vitest";
import { planDeparture } from "../src/account";

describe("account deletion: the household", () => {
  it("the last member takes the household with them", () => {
    expect(planDeparture(["a"], "a", "a")).toEqual({ deleteHousehold: true, members: [], ownerId: null });
  });

  it("a member leaves and the household stays, with the same owner", () => {
    expect(planDeparture(["a", "b", "c"], "a", "c")).toEqual({ deleteHousehold: false, members: ["a", "b"], ownerId: "a" });
  });

  it("an owner who leaves hands the household to the next member", () => {
    expect(planDeparture(["a", "b", "c"], "a", "a")).toEqual({ deleteHousehold: false, members: ["b", "c"], ownerId: "b" });
  });

  it("without a recorded owner the first member is the owner", () => {
    expect(planDeparture(["a", "b"], undefined, "a").ownerId).toBe("b");
    expect(planDeparture(["a", "b"], undefined, "b").ownerId).toBe("a");
  });
});
