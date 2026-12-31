import applet.MediaButtonsKt;
import applet.Track;
import applet.TransportKt;
import java.util.List;
import java.util.Set;

// Exercise the same button selection used by the notification and session.
class MediaChecks {
    private static Track item(String id, int second, Set<String> controls, boolean playing,
                              boolean buffering, boolean ad, boolean failed) {
        return new Track(id, "", "", playing, second, 60L, ad, buffering, controls,
            "", List.of(), 100, false, "", "", "", 1f, 0, 0, null, failed, "", "");
    }

    private static void expect(boolean result) {
        if (!result) throw new AssertionError();
    }

    public static void main(String[] args) {
        Set<String> song = Set.of("previous", "next", "repeat");
        var current = MediaButtonsKt.mediaButtons(item("a", 0, song, true, false, false, false));
        expect(current.getActions().equals(List.of("previous", "pause", "next")));
        expect(current.equals(MediaButtonsKt.mediaButtons(item("a", 1, song, true, false, false, false))));
        expect(!current.equals(MediaButtonsKt.mediaButtons(item("b", 1, song, true, false, false, false))));
        var paused = MediaButtonsKt.mediaButtons(item("a", 0, Set.of(), false, false, false, false));
        expect(paused.getActions().equals(List.of("play")));
        var waiting = MediaButtonsKt.mediaButtons(item("a", 0, Set.of(), false, true, false, false));
        expect(waiting.getActions().equals(List.of("pause")) && waiting.getStatus().equals("Buffering"));
        for (Track blocked : List.of(
            item("", 0, song, true, false, false, false),
            item("a", 0, song, true, false, true, false),
            item("a", 0, song, true, false, false, true))) {
            expect(MediaButtonsKt.mediaButtons(blocked) == null);
        }
        Set<String> episode = Set.of("rewind", "next");
        Track first = item("p", 7, episode, true, false, false, false);
        Track last = item("p", 52, episode, true, false, false, false);
        expect(MediaButtonsKt.mediaButtons(first).getActions().equals(List.of("rewind", "pause", "forward")));
        expect(MediaButtonsKt.episodeJump(first, "rewind") == 0L);
        expect(MediaButtonsKt.episodeJump(first, "forward") == 22L);
        expect(MediaButtonsKt.episodeJump(last, "rewind") == 37L);
        expect(MediaButtonsKt.episodeJump(last, "forward") == 60L);
        expect(MediaButtonsKt.episodeJump(last, "next") == null);
        expect(MediaButtonsKt.episodeJump(item("a", 0, song, true, false, false, false), "forward") == null);
        String id = "ABCDEFGHIJK";
        expect(TransportKt.shareLink(item(id, 0, song, true, false, false, false))
                .equals("https://music.youtube.com/watch?v=" + id));
        expect(TransportKt.shareLink(item(id + "&list=private", 0, song, true, false, false, false)) == null);
        expect(TransportKt.shareLink(item(id, 0, song, true, false, true, false)) == null);
        expect(TransportKt.shareLink(item(id, 0, song, true, false, false, true)) == null);
        System.out.println("Playback button, episode seek and item link checks passed");
    }
}
