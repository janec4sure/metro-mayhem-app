import app.metromayhem.PlannerKt;
import java.util.*;

/** Replays the same seeded network under a closure after the second stop. */
public class DisruptionStress {
    static int run(int[][] original,int[] reward,int[] service,int budget,boolean optimal,int[][] changed) {
        int n=reward.length, last=n,score=0,elapsed=0,count=0;
        boolean[] done=new boolean[n];
        while(true) {
            int[][] source=count>=2?changed:original;
            List<Integer> available=new ArrayList<>();
            for(int i=0;i<n;i++) if(!done[i]) available.add(i);
            if(available.isEmpty()) break;
            int m=available.size();
            int[][] d=new int[m+1][m];int[] r=new int[m],s=new int[m];
            for(int i=0;i<m;i++) {
                int a=available.get(i);r[i]=reward[a];s[i]=service[a];d[m][i]=source[last][a];
                for(int j=0;j<m;j++) d[i][j]=source[a][available.get(j)];
            }
            int next=-1;
            if(optimal) {
                var plan=PlannerKt.solveRace(d,r,s,budget-elapsed,2,null,0,-1);
                if(!plan.getOrder().isEmpty()) next=available.get(plan.getOrder().get(0));
            } else {
                double best=-1;
                for(int i=0;i<m;i++) {
                    int cost=d[m][i]+(d[m][i]>0?2:0)+s[i];
                    double ratio=(double)r[i]/Math.max(1,cost);
                    if(cost<=budget-elapsed && ratio>best) {best=ratio;next=available.get(i);}
                }
            }
            if(next<0) break;
            int t=source[last][next];
            elapsed+=t+(t>0?2:0)+service[next];
            if(elapsed>budget) throw new AssertionError("Deadline exceeded");
            score+=reward[next];done[next]=true;last=next;count++;
        }
        return score;
    }
    public static void main(String[] args) {
        Random random=new Random(64192026);int wins=0,losses=0,ties=0,totalA=0,totalG=0;
        for(int trial=0;trial<250;trial++) {
            int n=10;int[][] d=new int[n+1][n],changed=new int[n+1][n];
            int[] r=new int[n],s=new int[n];
            for(int i=0;i<n;i++) {r[i]=10+random.nextInt(65);s[i]=2+random.nextInt(7);}
            for(int i=0;i<=n;i++) for(int j=0;j<n;j++) {
                d[i][j]=i==j?0:3+random.nextInt(18);
                changed[i][j]=i==j?0:random.nextDouble()<.18?1_000_000:d[i][j]+random.nextInt(12);
            }
            int a=run(d,r,s,85,true,changed),g=run(d,r,s,85,false,changed);
            totalA+=a;totalG+=g;if(a>g) wins++;else if(a<g) losses++;else ties++;
        }
        System.out.printf("250 disruption replays: planner %.1f pts, greedy %.1f pts; wins/ties/losses %d/%d/%d%n",
            totalA/250.0,totalG/250.0,wins,ties,losses);
    }
}
