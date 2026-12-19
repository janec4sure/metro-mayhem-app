import app.metromayhem.LivePlannerKt;
import app.metromayhem.Estimate;
import app.metromayhem.Leg;
import java.time.Instant;
import java.util.*;

public class CacheValidityChecks {
    static Leg leg(String mode,int minutes,String departure) {
        return new Leg(mode,"Test",minutes,departure,"","","",false,java.util.List.of());
    }
    public static void main(String[] args) {
        long now=Instant.parse("2026-12-19T13:00:00Z").toEpochMilli();
        Estimate trip=new Estimate(20,Arrays.asList(
            leg("walking",5,"2026-12-19T13:00:00"),
            leg("tube",15,"2026-12-19T13:10:00")));
        if(!LivePlannerKt.estimateUsableAt(trip,now+120000,now,now) ||
            !LivePlannerKt.estimateUsableAt(trip,now+300000,now,now) ||
            LivePlannerKt.estimateUsableAt(trip,now+301000,now,now))
            throw new AssertionError("Boarding deadline includes access walk");
        Estimate later=new Estimate(10,Collections.singletonList(leg("bus",10,"2026-12-19T13:30:00")));
        if(!LivePlannerKt.estimateUsableAt(later,now+600000,now,now+600000))
            throw new AssertionError("Valid routes must survive a one-minute cooldown");
        Estimate walk=new Estimate(8,Collections.singletonList(leg("walking",8,"2026-12-19T13:00:00")));
        if(!LivePlannerKt.estimateUsableAt(walk,now+3600000,now,now+3600000))
            throw new AssertionError("Walking has no boarding deadline");
        Estimate unknown=new Estimate(10,Collections.singletonList(leg("bus",10,"")));
        if(LivePlannerKt.estimateUsableAt(unknown,now+300000,now,now+300000))
            throw new AssertionError("Undated transit estimates must expire");
        System.out.println("Journey validity checks passed");
    }
}
