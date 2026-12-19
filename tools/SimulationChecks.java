import app.metromayhem.SimulationKt;
import app.metromayhem.TravelHintsKt;
import app.metromayhem.LivePlannerKt;
import app.metromayhem.TransitHttpError;
import app.metromayhem.RouteIssue;
import java.time.*;
import java.time.format.DateTimeFormatter;

public class SimulationChecks {
    public static void main(String[] args) {
        var fmt=DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm");
        for(String instant:new String[]{"2026-03-29T00:59:00Z","2026-03-29T01:00:00Z",
                "2026-10-25T00:59:00Z","2026-10-25T01:00:00Z","2024-02-29T23:59:00Z",
                "2026-12-31T23:59:00Z"}) {
            var i=Instant.parse(instant);
            String expected=fmt.format(i.atZone(ZoneId.of("Europe/London")));
            String actual=SimulationKt.londonNow(i.toEpochMilli());
            if(!expected.equals(actual)) throw new AssertionError(instant+" "+actual+" != "+expected);
        }
        for(String invalid:new String[]{"2025-02-29T12:00","2026-13-01T00:00","2026-01-01T24:00","bad"})
            if(SimulationKt.validSimulationTime(invalid)) throw new AssertionError(invalid);
        if(!SimulationKt.validSimulationTime("2024-02-29T23:59")) throw new AssertionError();
        if(!TravelHintsKt.addLocalMinutes("2024-02-29T23:55",10).equals("2024-03-01T00:05")) throw new AssertionError();
        if(LivePlannerKt.issueFor(new TransitHttpError(429,false,60000,""))!=RouteIssue.RATE_LIMIT) throw new AssertionError();
        var leg=new app.metromayhem.Leg("tube","Test",5,"2026-12-19T09:10:00","2026-12-19T09:15:00","","",false,java.util.List.of());
        var estimate=new app.metromayhem.Estimate(5,java.util.List.of(leg));
        long board=Instant.parse("2026-12-19T09:10:00Z").toEpochMilli();
        if(!LivePlannerKt.estimateUsableAt(estimate,board,board-60000,board-60000) ||
           LivePlannerKt.estimateUsableAt(estimate,board+60000,board-60000,board-60000) ||
           LivePlannerKt.estimateUsableAt(estimate,board+86400000,board-60000,board-60000))
            throw new AssertionError("Departure expiry");
        System.out.println("Simulation calendar and failure classification checks passed.");
    }
}
