import app.metromayhem.CsvKt;
import app.metromayhem.CsvPoint;
import app.metromayhem.PlannerKt;
import app.metromayhem.Plan;
import java.nio.file.*;
import java.util.*;

public class FixtureChecks {
    public static void main(String[] args) throws Exception {
        int files=0, rows=0;
        try(var paths=Files.list(Path.of("tests/fixtures/historical"))) {
            for(Path path:paths.filter(p->p.toString().endsWith(".csv")).sorted().toList()) {
                var points=CsvKt.readCsv(Files.readString(path));
                int n=points.size();
                if(n<1 || n>16) throw new AssertionError(path+" invalid count");
                double[][] pos=new double[n][2];
                int[] rewards=new int[n],service=new int[n];
                Set<String> names=new HashSet<>();
                for(int i=0;i<n;i++) {
                    CsvPoint p=points.get(i);
                    String[] xy=p.getStation().split(",");
                    if(xy.length!=2 || !names.add(p.getName())) throw new AssertionError(path+" invalid row "+i);
                    pos[i][0]=Double.parseDouble(xy[0]);pos[i][1]=Double.parseDouble(xy[1]);
                    if(pos[i][0]<51.3 || pos[i][0]>51.7 || pos[i][1]<-.5 || pos[i][1]>.3)
                        throw new AssertionError(path+" outside London");
                    rewards[i]=p.getPoints()+p.getBonus();service[i]=p.getService();
                }
                // Synthetic distance-based travel costs exercise the solver without network access.
                int[][] travel=new int[n+1][n];
                for(int i=0;i<=n;i++) for(int j=0;j<n;j++) {
                    double lat=i==n?51.505:pos[i][0], lon=i==n?-.12:pos[i][1];
                    double km=111*Math.hypot(lat-pos[j][0],(lon-pos[j][1])*.623);
                    travel[i][j]=i==j?0:Math.max(1,(int)Math.ceil(km*3));
                }
                Plan plan=PlannerKt.solveRace(travel,rewards,service,120,2,null,0,-1);
                if(plan.getOrder().isEmpty() || plan.getMinutes()>120)
                    throw new AssertionError(path+" infeasible plan");
                files++;rows+=n;
                System.out.println(path.getFileName()+" · "+n+" rows · simulated "+plan.getPoints()+" pts");
            }
        }
        if(files!=6) throw new AssertionError("Expected six fixtures");
        System.out.println(files+" historical CSVs parsed and planned, "+rows+" rows.");
    }
}
