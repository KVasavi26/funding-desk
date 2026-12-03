package desk;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

public class LedgerTest {
    static Map<String,String> command(String action,String actor,String... pairs) {
        var p=new HashMap<String,String>();
        p.put("token",UUID.randomUUID().toString()); p.put("actor",actor); p.put("action",action);
        for(int i=0;i<pairs.length;i+=2)p.put(pairs[i],pairs[i+1]);
        return p;
    }
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static void expect(Ledger l,Map<String,String> p,int status)throws Exception {
        try{l.command(p);throw new AssertionError("Expected rejection");}
        catch(Ledger.Problem e){check(e.status==status);}
    }
    public static void main(String[] args)throws Exception {
        var db=Files.createTempDirectory("funding-test").resolve("ledger.db").toString();
        var l=new Ledger(db);
        var create=command("budget","Mira","name","Equipment","amount","10000");
        String budget=l.command(create);
        check(l.command(create).equals(budget));
        create.put("amount","9000");expect(l,create,409);
        String a=l.command(command("submit","Asha","budget",budget,"title","Keyboard","amount","7000"));
        String b=l.command(command("submit","Asha","budget",budget,"title","Monitor","amount","7000"));
        expect(l,command("approve","asha","id",a,"version","1","note","review"),403);
        expect(l,command("approve","Mira","id",a,"version","2","note","review"),409);
        var start=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        List<Future<Boolean>> outcomes=new ArrayList<>();
        try {
            for(String id:List.of(a,b)) outcomes.add(pool.submit(()->{
                start.await();
                try{l.command(command("approve","Mira","id",id,"version","1","note","reviewed"));return true;}
                catch(Ledger.Problem e){check(e.status==409);return false;}
            }));
            start.countDown();
            check(outcomes.get(0).get()!=outcomes.get(1).get());
        } finally {pool.shutdownNow();}
        var state=new Ledger(db).snapshot();
        var balances=(List<?>)state.get("budgets");
        check(((Number)((Map<?,?>)balances.get(0)).get("spent")).longValue()==7000);
        check(((List<?>)state.get("history")).size()==4);
        System.out.println("PASS replay, conflicting key, self approval, stale review, competing approvals, rollback, persistence");
    }
}
