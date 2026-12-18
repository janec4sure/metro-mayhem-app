import app.metromayhem.Plan;
import app.metromayhem.PlannerKt;
import java.util.*;

/** Independent brute-force oracle for small directed race instances. */
public class PlannerStress {
    static final int INF=1_000_000;
    static int best;
    static void brute(int[][] d,int[] r,int[] s,int budget,int buffer,int[] finish,int reserve,
                      int mask,int last,int elapsed,int score) {
        int end=finish==null?0:finish[last];
        if(end<INF && elapsed+end+(end>0?buffer:0)+(finish==null?0:reserve)<=budget)
            best=Math.max(best,score);
        for(int j=0;j<r.length;j++) if((mask&(1<<j))==0 && d[last][j]<INF) {
            int t=elapsed+d[last][j]+(d[last][j]>0?buffer:0)+s[j];
            if(t<=budget) brute(d,r,s,budget,buffer,finish,reserve,mask|(1<<j),j,t,score+r[j]);
        }
    }
    static void check(int[][] d,int[] r,int[] s,int budget,int buffer,int[] finish,int reserve) {
        best=0;
        brute(d,r,s,budget,buffer,finish,reserve,0,r.length,0,0);
        Plan p=PlannerKt.solveRace(d,r,s,budget,buffer,finish,reserve,-1);
        if(p.getPoints()!=best) throw new AssertionError("Expected "+best+" got "+p);
        int last=r.length,t=0,score=0; Set<Integer> seen=new HashSet<>();
        for(int j:p.getOrder()) {
            if(!seen.add(j) || d[last][j]>=INF) throw new AssertionError("Invalid path "+p);
            t+=d[last][j]+(d[last][j]>0?buffer:0)+s[j];score+=r[j];last=j;
        }
        if(score!=p.getPoints() || t!=p.getMinutes()) throw new AssertionError("Bad accounting "+p);
        if(!seen.isEmpty() && finish!=null && t+finish[last]+(finish[last]>0?buffer:0)+reserve>budget)
            throw new AssertionError("Missed finish "+p);
    }
    public static void main(String[] args) {
        Random random=new Random(9142026);
        for(int trial=0;trial<1500;trial++) {
            int n=1+random.nextInt(9),budget=5+random.nextInt(65),buffer=random.nextInt(4),reserve=random.nextInt(8);
            int[][] d=new int[n+1][n];int[] r=new int[n],s=new int[n],f=new int[n+1];
            for(int i=0;i<=n;i++) {
                f[i]=random.nextDouble()<.08?INF:random.nextInt(15);
                for(int j=0;j<n;j++) d[i][j]=i==j?0:random.nextDouble()<.12?INF:1+random.nextInt(20);
                if(i<n) {r[i]=random.nextInt(100);s[i]=random.nextInt(9);}
            }
            check(d,r,s,budget,buffer,trial%2==0?f:null,reserve);
            // Simulate a sudden closure and a large delay, then solve again.
            for(int k=0;k<n;k++) {int a=random.nextInt(n+1),b=random.nextInt(n);d[a][b]=random.nextBoolean()?INF:d[a][b]+25;}
            check(d,r,s,budget,buffer,trial%2==0?f:null,reserve);
        }
        int n=16;int[][] d=new int[n+1][n];int[] r=new int[n],s=new int[n];
        for(int i=0;i<=n;i++) for(int j=0;j<n;j++) d[i][j]=i==j?0:4+random.nextInt(12);
        Arrays.fill(r,40);Arrays.fill(s,4);
        long start=System.nanoTime();
        Plan p=PlannerKt.solveRace(d,r,s,180,2,null,0,-1);
        System.out.println("3000 oracle comparisons passed. 16-stop plan: "+p+
            " in "+(System.nanoTime()-start)/1_000_000+" ms");
    }
}
