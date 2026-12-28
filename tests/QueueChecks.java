import applet.QueuePlan;
import applet.QueueRequest;
import java.util.List;
import java.util.ArrayList;

class QueueChecks {
    private static void expect(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    public static void main(String[] args) {
        // Source positions distinguish copies of a track even with identical titles.
        var positions = new ArrayList<>(List.of(25, 27, 28));
        var plan = QueuePlan.Companion.start("page", 1, positions);
        positions.clear();
        expect(plan.getOrder().equals(List.of(25, 27, 28)));
        expect(plan.next(26) == 25 && plan.next(25) == 27 && plan.next(28) == null);
        expect(plan.move(27, -1) == plan && plan.move(25, 3) == plan);
        expect(plan.move(26, 1) == plan && plan.remove(26) == plan);
        var moved = plan.move(28, 0);
        expect(moved.getOrder().equals(List.of(28, 25, 27)));
        expect(moved.move(28, 2).getOrder().equals(plan.getOrder()));
        expect(moved.next(28) == 25);
        var removed = moved.remove(25);
        expect(removed.getOrder().equals(List.of(28, 27)));
        expect(removed.next(28) == 27);
        expect(removed.undo().getOrder().equals(moved.getOrder()));
        expect(!removed.undo().getCanUndo());
        var cleared = removed.clear();
        expect(cleared.getOrder().isEmpty() && cleared.next(28) == null);
        expect(cleared.undo().getOrder().equals(removed.getOrder()));
        expect(QueuePlan.Companion.start("", 0, List.of(1)) == null);
        expect(QueuePlan.Companion.start("page", 0, List.of(24, 25)) == null);
        expect(QueuePlan.Companion.start("page", 1, List.of(25, 25)) == null);
        expect(QueuePlan.Companion.start("page", 1, List.of(26, 25)) == null);
        expect(QueuePlan.Companion.start("page", 1, List.of()) == null);
        var request = new QueueRequest("page", 27, "gesture");
        expect(!request.confirmedBy("page", 28));
        expect(!request.confirmedBy("replaced", 27));
        expect(!request.confirmedBy("page", -1));
        expect(request.confirmedBy("page", 27));
        System.out.println("Queue order, undo and selection checks passed");
    }
}
