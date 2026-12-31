import applet.EpisodeEntry;
import applet.EpisodePage;
import applet.PageSuggestions;
import applet.OrderEntry;
import applet.LocalCatalogKt;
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
        var suggestions = new PageSuggestions(List.of(
            "After Midnight", "Midnight Quartet", "Midnight", "MIDNIGHT", "Café Society",
            "Midnight Two", "Midnight Three", "Midnight Four", "Midnight Five"
        ));
        expect(suggestions.matching("", List.of()).isEmpty());
        expect(suggestions.matching("midnight", List.of()).equals(List.of(
            "Midnight", "Midnight Quartet", "Midnight Two", "Midnight Three", "Midnight Four")));
        expect(suggestions.matching("midnight", List.of("MIDNIGHT")).get(0).equals("Midnight Quartet"));
        expect(suggestions.matching("cafe", List.of()).equals(List.of("Café Society")));
        expect(suggestions.recentMatches("CAFE", List.of("Café Society")).equals(List.of("Café Society")));
        expect(suggestions.matching("quartet   mid", List.of()).equals(List.of("Midnight Quartet")));
        expect(new PageSuggestions(List.of("Next")).matching("mid", List.of()).isEmpty());

        var rows = List.of(new OrderEntry("header", "", null),
            new OrderEntry("first", "Shows", "Zoom"), new OrderEntry("copy", "Shows", "Zoom"),
            new OrderEntry("third", "Shows", "Atlas"), new OrderEntry("a", "Songs", "Bravo"),
            new OrderEntry("b", "Songs", "Alpha"), new OrderEntry("suggestion", "Songs", null));
        expect(LocalCatalogKt.orderPage(rows, "A to Z").equals(
            List.of("header", "third", "first", "copy", "b", "a", "suggestion")));
        expect(LocalCatalogKt.orderPage(rows, "Z to A").equals(
            List.of("header", "first", "copy", "third", "a", "b", "suggestion")));
        expect(LocalCatalogKt.orderPage(rows, "Site order").equals(rows.stream().map(OrderEntry::getId).toList()));
        System.out.println("Episode, suggestion and shelf ordering checks passed");
    }
}
