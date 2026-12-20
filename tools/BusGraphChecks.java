import app.metromayhem.LondonBusGraph;
import app.metromayhem.StationDistances;
import app.metromayhem.PlannerKt;
import kotlin.Pair;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlinx.coroutines.BuildersKt;
import java.util.*;

public class BusGraphChecks {
    public static void main(String[] args) throws Exception {
        List<Pair<Double,Double>> positions=new ArrayList<>();
        double[][] coords={{51.501,-0.124},{51.513,-0.089},{51.530,-0.123},
            {51.496,-0.144},{51.518,-0.081},{51.515,-0.175},{51.505,-0.086},
            {51.495,-0.101},{51.529,-0.133},{51.504,-0.152},{51.523,-0.158},
            {51.503,-0.113},{51.515,-0.120},{51.516,-0.131},{51.465,-0.192},{51.500,-0.142}};
        for(double[] p:coords) positions.add(new Pair<>(p[0],p[1]));
        long start=System.nanoTime();
        int[][] costs=BuildersKt.runBlocking(EmptyCoroutineContext.INSTANCE,
            (scope,cont) -> LondonBusGraph.INSTANCE.estimates(positions,48,true,cont));
        long mixedTime=System.nanoTime()-start;
        int[][] busOnly=BuildersKt.runBlocking(EmptyCoroutineContext.INSTANCE,
            (scope,cont) -> LondonBusGraph.INSTANCE.estimates(positions,48,false,cont));
        int[][] rail=app.metromayhem.LondonRailGraph.INSTANCE.coordinateEstimates(positions,48);
        int improvements=0;
        for(int i=0;i<costs.length;i++) for(int j=0;j<costs.length;j++) if(i!=j) {
            if(costs[i][j]>busOnly[i][j]) throw new AssertionError("Unified search lost a bus path");
            if(costs[i][j]<Math.min(busOnly[i][j],rail[i][j])) improvements++;
        }
        int reachable=0;
        for(int i=0;i<costs.length;i++) for(int j=0;j<costs.length;j++)
            if(i!=j && costs[i][j]<PlannerKt.UNREACHABLE) {
                if(costs[i][j]<=0) throw new AssertionError("Invalid duration");
                reachable++;
            }
        if(reachable<100) throw new AssertionError("Insufficient bus coverage: "+reachable);
        System.out.printf("Multimodal graph: %d reachable pairs, %d mixed improvements in %.2fs%n",
            reachable,improvements,mixedTime/1e9);
    }
}
