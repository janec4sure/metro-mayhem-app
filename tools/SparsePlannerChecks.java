import app.metromayhem.PlannerKt;
import app.metromayhem.LondonRailGraph;
import app.metromayhem.StationNames;
import app.metromayhem.StationDistances;
import kotlin.Pair;
import java.util.*;

public class SparsePlannerChecks {
    public static void main(String[] args) {
        int n=16;
        int[][] travel=new int[n+1][n];
        for(int[] row:travel) Arrays.fill(row,PlannerKt.UNREACHABLE);
        int[] reward=new int[n], service=new int[n];
        Arrays.fill(reward,1);
        Arrays.fill(service,4);
        for(int i=0;i<n;i++) travel[n][i]=5+i;
        Set<Pair<Integer,Integer>> attempted=new HashSet<>();
        for(int round=0;round<4;round++) {
            List<Pair<Integer,Integer>> batch=PlannerKt.suggestEdges(
                travel,reward,service,180,2,null,0,3,attempted,12,new int[n][n]);
            if(batch.size()>12 || new HashSet<>(batch).size()!=batch.size())
                throw new AssertionError("Invalid batch");
            for(Pair<Integer,Integer> edge:batch) {
                int a=edge.getFirst(), b=edge.getSecond();
                if(a==b || a==n || !attempted.add(edge))
                    throw new AssertionError("Repeated or invalid edge");
                travel[a][b]=8;
            }
        }
        if(attempted.isEmpty() || attempted.size()>48)
            throw new AssertionError("Request budget exceeded");
        int[][] graph=LondonRailGraph.INSTANCE.estimates(Arrays.asList(
            "910GTOTCTRD","910GFRNDXR","910GLIVSTLL","910GWOLWXR","unknown"));
        if(graph[0][1]>=PlannerKt.UNREACHABLE || graph[1][2]>=PlannerKt.UNREACHABLE ||
            graph[2][3]>=PlannerKt.UNREACHABLE || graph[0][4]!=PlannerKt.UNREACHABLE)
            throw new AssertionError("Elizabeth line graph coverage");
        String westminster=StationNames.INSTANCE.resolve("HUBWSM","Westminster");
        String charing=StationNames.INSTANCE.resolve("Charing Cross","Charing Cross");
        if(!westminster.equals("940GZZLUWSM") || !charing.equals("940GZZLUCHX") ||
           StationDistances.INSTANCE.kilometres(new Pair<>(51.50132,-0.124861),westminster)>0.01)
            throw new AssertionError("Imported station resolution");
        System.out.println("Sparse search checked "+attempted.size()+" of 240 directed edges");
    }
}
