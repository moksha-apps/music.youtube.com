import applet.LibraryChoices;
import applet.ProfileChoices;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Run on the host against the Kotlin classes from the default Dev build.
class PreferenceChecks {
    private static void expect(boolean result) {
        if (!result) throw new AssertionError();
    }

    public static void main(String[] args) {
        String one = "a".repeat(32), two = "b".repeat(32), three = "c".repeat(32);
        ProfileChoices profiles = new ProfileChoices(Map.of(
            "slots", String.join(",", one, "stale", two, three, two),
            "order", String.join(",", three, two, one, two),
            "deleting", Set.of(one, "invalid"),
            "pending", Set.of(one, two),
            "selected", 2,
            "classic", true
        ));
        expect(profiles.getSlots().equals(List.of(two, three)));
        expect(profiles.getOrder().equals(List.of(three, two)));
        expect(profiles.getSelected() == 0);
        expect(profiles.getPending().equals(Set.of(two)));
        expect(profiles.getDeleting().equals(Set.of(one)));
        expect(profiles.getClassic());

        ProfileChoices changed = new ProfileChoices(Map.of(
            "slots", String.join(",", "invalid", one, two, three),
            "selected", 2, "pending", Set.of(false, three), "order", 5
        ));
        expect(changed.getSelected() == 1 && changed.getSlots().get(1).equals(two));
        expect(changed.getPending().equals(Set.of(three)) && changed.getOrder().equals(changed.getSlots()));
        ProfileChoices empty = new ProfileChoices(Map.of("classic", "wrong", "selected", -1));
        expect(empty.getSlots().isEmpty() && empty.getSelected() == 0 && !empty.getClassic());
        Set<String> allowed = Set.of("/library/songs", "/library/albums");
        LibraryChoices grid = new LibraryChoices("/library/songs|Z to A|grid", allowed);
        expect(grid.getGrid() && grid.getOrder().equals("Z to A"));
        expect(grid.getCollection().equals("/library/songs"));
        for (Object value : List.of(1, "/watch|unknown|unknown", "/library/songs|Z to A|grid|extra")) {
            LibraryChoices restored = new LibraryChoices(value, allowed);
            expect(restored.getCollection().equals("/library"));
            expect(!restored.getGrid() && restored.getOrder().equals("Site order"));
        }
        System.out.println("Profile and library preference checks passed");
    }
}
