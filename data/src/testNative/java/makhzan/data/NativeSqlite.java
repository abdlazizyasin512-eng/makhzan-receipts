package makhzan.data;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.util.*;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;
import static java.lang.foreign.ValueLayout.*;

/** مشغّل للاختبارات فقط: يستدعي libsqlite3 مباشرة (FFM، معاينة في JDK 21). */
public final class NativeSqlite implements ScriptDb {
    private static final Linker L = Linker.nativeLinker();
    private static final SymbolLookup LIB = SymbolLookup.libraryLookup("libsqlite3.so.0", Arena.global());
    private static MethodHandle f(String n, MemoryLayout ret, MemoryLayout... a) {
        return L.downcallHandle(LIB.find(n).orElseThrow(), FunctionDescriptor.of(ret, a));
    }
    private static final MethodHandle OPEN = f("sqlite3_open", JAVA_INT, ADDRESS, ADDRESS),
        CLOSE = f("sqlite3_close", JAVA_INT, ADDRESS), ERR = f("sqlite3_errmsg", ADDRESS, ADDRESS),
        EXEC = f("sqlite3_exec", JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
        PREP = f("sqlite3_prepare_v2", JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS),
        STEP = f("sqlite3_step", JAVA_INT, ADDRESS), FIN = f("sqlite3_finalize", JAVA_INT, ADDRESS),
        BTEXT = f("sqlite3_bind_text", JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS),
        BLONG = f("sqlite3_bind_int64", JAVA_INT, ADDRESS, JAVA_INT, JAVA_LONG),
        BNULL = f("sqlite3_bind_null", JAVA_INT, ADDRESS, JAVA_INT),
        TYPE = f("sqlite3_column_type", JAVA_INT, ADDRESS, JAVA_INT),
        CTEXT = f("sqlite3_column_text", ADDRESS, ADDRESS, JAVA_INT),
        CLONG = f("sqlite3_column_int64", JAVA_LONG, ADDRESS, JAVA_INT),
        COUNT = f("sqlite3_column_count", JAVA_INT, ADDRESS),
        VER = f("sqlite3_libversion", ADDRESS);

    private final MemorySegment db;
    private int depth = 0;

    private static String str(MemorySegment p) { return p.reinterpret(Long.MAX_VALUE).getUtf8String(0); }
    public static String version() { try { return str((MemorySegment) VER.invoke()); } catch (Throwable t) { throw wrap(t); } }

    public NativeSqlite(String path) {
        try (Arena a = Arena.ofConfined()) {
            MemorySegment out = a.allocate(ADDRESS);
            check((int) OPEN.invoke(a.allocateUtf8String(path), out), null);
            db = out.get(ADDRESS, 0);
        } catch (Throwable t) { throw wrap(t); }
    }

    private static RuntimeException wrap(Throwable t) {
        if (t instanceof RuntimeException r) return r;
        if (t instanceof Error e) throw e;
        return new RuntimeException(t);
    }
    private void check(int rc, MemorySegment h) throws Throwable {
        if (rc != 0) throw new SqlError(db == null ? "open failed " + rc : str((MemorySegment) ERR.invoke(db)));
    }

    @Override public void script(String sql) {
        try (Arena a = Arena.ofConfined()) {
            check((int) EXEC.invoke(db, a.allocateUtf8String(sql), MemorySegment.NULL, MemorySegment.NULL, MemorySegment.NULL), null);
        } catch (Throwable t) { throw wrap(t); }
    }

    private <T> List<T> run(String sql, Object[] args, Function1<? super Row, ? extends T> map) {
        try (Arena a = Arena.ofConfined()) {
            MemorySegment out = a.allocate(ADDRESS);
            check((int) PREP.invoke(db, a.allocateUtf8String(sql), -1, out, MemorySegment.NULL), null);
            MemorySegment st = out.get(ADDRESS, 0);
            try {
                for (int i = 0; i < args.length; i++) {
                    Object v = args[i]; int rc;
                    if (v == null) rc = (int) BNULL.invoke(st, i + 1);
                    else if (v instanceof String s) rc = (int) BTEXT.invoke(st, i + 1, a.allocateUtf8String(s), -1, MemorySegment.ofAddress(-1));
                    else if (v instanceof Boolean b) rc = (int) BLONG.invoke(st, i + 1, b ? 1L : 0L);
                    else if (v instanceof Long || v instanceof Integer) rc = (int) BLONG.invoke(st, i + 1, ((Number) v).longValue());
                    else throw new IllegalArgumentException("type " + v.getClass());
                    check(rc, null);
                }
                List<T> rows = new ArrayList<>();
                while (true) {
                    int rc = (int) STEP.invoke(st);
                    if (rc == 101) return rows;
                    if (rc != 100) throw new SqlError(str((MemorySegment) ERR.invoke(db)));
                    if (map == null) continue;
                    int n = (int) COUNT.invoke(st);
                    Object[] row = new Object[n];
                    for (int i = 0; i < n; i++) {
                        int type = (int) TYPE.invoke(st, i);
                        if (type == 1) row[i] = (long) CLONG.invoke(st, i);
                        else if (type != 5) row[i] = str((MemorySegment) CTEXT.invoke(st, i));
                    }
                    rows.add(map.invoke(new Row() {
                        public String str(int i) { return row[i] == null ? null : row[i].toString(); }
                        public Long num(int i) { return (Long) row[i]; }
                    }));
                }
            } finally { FIN.invoke(st); }
        } catch (Throwable t) { throw wrap(t); }
    }

    @Override public void exec(String sql, Object... args) { run(sql, args, null); }
    @Override public <T> List<T> query(String sql, Object[] args, Function1<? super Row, ? extends T> map) { return run(sql, args, map); }

    @Override public <T> T tx(Function0<? extends T> block) {
        if (depth > 0) return block.invoke();
        script("BEGIN IMMEDIATE");
        depth++;
        boolean ok = false;
        try { T r = block.invoke(); script("COMMIT"); ok = true; return r; }
        finally { depth--; if (!ok) { try { script("ROLLBACK"); } catch (RuntimeException ignored) { } } }
    }

    @Override public void close() { try { CLOSE.invoke(db); } catch (Throwable t) { throw wrap(t); } }
}
