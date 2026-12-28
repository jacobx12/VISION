import sk.vision.assistant.CerebroMemory;

public class TestMemory {
    static int n;
    static void check(boolean ok){if(!ok)throw new AssertionError("case "+(n+1));n++;}

    static final class MemStorage implements CerebroMemory.Storage {
        String value = "";
        public String read(){ return value; }
        public void write(String v){ value = v; }
    }

    public static void main(String[] args){
        MemStorage st = new MemStorage();
        CerebroMemory mem = new CerebroMemory(st);
        String id = mem.remember(CerebroMemory.Kind.FACT, "personal",
                "Používateľ býva v Rimavskej Sobote", 0.9f);
        check(!id.isEmpty());
        check(mem.snapshot().size() == 1);
        // exact duplicate refreshes in place
        mem.remember(CerebroMemory.Kind.FACT, "personal",
                "Používateľ býva v Rimavskej Sobote", 0.9f);
        check(mem.snapshot().size() == 1);
        // 8.9: correction replaces the old record, same id, no duplicate
        String fixed = mem.correct(CerebroMemory.Kind.FACT, "personal",
                "Rimavskej Sobote", "Používateľ býva v Banskej Bystrici", 0.95f);
        check(fixed.equals(id));
        check(mem.snapshot().size() == 1);
        check(mem.snapshot().get(0).text.contains("Banskej Bystrici"));
        // correction with no match stores a new record
        mem.correct(CerebroMemory.Kind.FACT, "personal",
                "neexistujúci fragment", "Používateľ má rád pizzu", 0.8f);
        check(mem.snapshot().size() == 2);
        // persistence round-trip through storage
        CerebroMemory mem2 = new CerebroMemory(st);
        check(mem2.snapshot().size() == 2);
        // forget by id
        mem2.forget(id);
        check(mem2.snapshot().size() == 1);
        check(mem2.snapshot().get(0).text.contains("pizzu"));
        System.out.println("Memory Engine 2.0 checks passed: " + n);
    }
}
