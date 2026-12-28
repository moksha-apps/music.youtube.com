import applet.EpisodeEntry;
import applet.EpisodePage;
import java.util.List;

class CatalogChecks {
    private static void expect(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    public static void main(String[] args) {
        var page = new EpisodePage(List.of(
            new EpisodeEntry("unknown", "", ""),
            new EpisodeEntry("one", "Unplayed", "2025-03-01"),
            new EpisodeEntry("two", "In progress", ""),
            new EpisodeEntry("three", "Played", "2025-03-02"),
            new EpisodeEntry("repeat", "Unplayed", "2025-03-01"),
            new EpisodeEntry("four", "Unplayed", "2025-04-01")
        ));
        expect(page.getDated());
        expect(page.orderedIds("Unplayed", false).equals(List.of("one", "repeat", "four")));
        expect(page.orderedIds("Unplayed", true).equals(List.of("four", "one", "repeat")));
        expect(page.orderedIds("", true).equals(List.of("four", "three", "one", "repeat", "unknown", "two")));
        expect(page.orderedIds("In progress", true).equals(List.of("two")));
        expect(page.orderedIds("Played", false).equals(List.of("three")));
        var missing = new EpisodePage(List.of(new EpisodeEntry("unknown", "", "")));
        expect(!missing.getDated() && missing.getStates().isEmpty());
        expect(missing.orderedIds("Unplayed", false).isEmpty());
        System.out.println("Episode order, status and missing data checks passed");
    }
}
