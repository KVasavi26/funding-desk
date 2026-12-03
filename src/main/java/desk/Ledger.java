package desk;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;

/** Every command, its audit entry and its replay receipt share one transaction. */
public final class Ledger {
    private final String url;
    public Ledger(String file) throws SQLException {
        url = "jdbc:sqlite:" + file;
        try (var connection = open(); var sql = connection.createStatement()) {
            sql.execute("PRAGMA journal_mode=WAL");
            sql.execute("CREATE TABLE IF NOT EXISTS budgets(id TEXT PRIMARY KEY, name TEXT NOT NULL UNIQUE COLLATE NOCASE, ceiling INTEGER NOT NULL CHECK(ceiling>0), spent INTEGER NOT NULL DEFAULT 0 CHECK(spent BETWEEN 0 AND ceiling))");
            sql.execute("CREATE TABLE IF NOT EXISTS requests(id TEXT PRIMARY KEY, budget TEXT NOT NULL REFERENCES budgets(id), title TEXT NOT NULL, requester TEXT NOT NULL, amount INTEGER NOT NULL CHECK(amount>0), status TEXT NOT NULL, version INTEGER NOT NULL)");
            sql.execute("CREATE TABLE IF NOT EXISTS history(seq INTEGER PRIMARY KEY, entity TEXT NOT NULL, actor TEXT NOT NULL, action TEXT NOT NULL, note TEXT NOT NULL, at TEXT DEFAULT CURRENT_TIMESTAMP)");
            sql.execute("CREATE TABLE IF NOT EXISTS receipts(token TEXT PRIMARY KEY, signature TEXT NOT NULL, entity TEXT NOT NULL)");
        }
    }
    private Connection open() throws SQLException {
        var c = DriverManager.getConnection(url);
        try (var s = c.createStatement()) {
            s.execute("PRAGMA busy_timeout=5000");
            s.execute("PRAGMA foreign_keys=ON");
        }
        return c;
    }
    static final class Problem extends RuntimeException {
        final int status;
        Problem(int status, String message) { super(message); this.status = status; }
    }
    private static String field(Map<String,String> input, String name, int limit) {
        var v = input.getOrDefault(name, "").strip();
        if (v.isEmpty() || v.length() > limit) throw new Problem(400, "Invalid " + name);
        return v;
    }
    private static long number(Map<String,String> p, String key) {
        try {
            long n = Long.parseLong(p.getOrDefault(key, ""));
            if (n < 1 || n > 100_000_000_000L) throw new NumberFormatException();
            return n;
        } catch (NumberFormatException e) { throw new Problem(400, "Invalid " + key); }
    }
    private static PreparedStatement prepare(Connection c, String sql, Object... args) throws SQLException {
        var ps = c.prepareStatement(sql);
        for (int i=0; i<args.length; i++) ps.setObject(i+1, args[i]);
        return ps;
    }
    static List<Map<String,Object>> rows(Connection c, String sql, Object... args) throws SQLException {
        try (var ps = prepare(c, sql, args); var rs = ps.executeQuery()) {
            var result = new ArrayList<Map<String,Object>>();
            while (rs.next()) {
                var row = new LinkedHashMap<String,Object>();
                for (int i=1; i<=rs.getMetaData().getColumnCount(); i++)
                    row.put(rs.getMetaData().getColumnLabel(i), rs.getObject(i));
                result.add(row);
            }
            return result;
        }
    }
    private static int update(Connection c, String sql, Object... args) throws SQLException {
        try (var ps = prepare(c, sql, args)) { return ps.executeUpdate(); }
    }
    public Map<String,Object> snapshot() throws SQLException {
        try (var c = open()) {
            c.setAutoCommit(false);
            return Map.of("budgets", rows(c,"SELECT * FROM budgets ORDER BY name"),
                "requests", rows(c,"SELECT r.*, b.name AS budgetName FROM requests r JOIN budgets b ON r.budget=b.id ORDER BY r.rowid DESC"),
                "history", rows(c,"SELECT * FROM history ORDER BY seq DESC LIMIT 100"));
        }
    }
    public String command(Map<String,String> p) throws Exception {
        String token = field(p,"token",80);
        String actor = field(p,"actor",50);
        String action = field(p,"action",20);
        String signature = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(Json.encode(new TreeMap<>(p)).getBytes(StandardCharsets.UTF_8)));
        try (var c = open(); var tx = c.createStatement()) {
            tx.execute("BEGIN IMMEDIATE");
            try {
                var previous = rows(c,"SELECT * FROM receipts WHERE token=?",token);
                if (!previous.isEmpty()) {
                    var receipt = previous.get(0);
                    if (!signature.equals(receipt.get("signature"))) throw new Problem(409,"Retry key belongs to a different command");
                    tx.execute("COMMIT");
                    return (String)receipt.get("entity");
                }
                String id = UUID.randomUUID().toString();
                String note;
                switch (action) {
                    case "budget" -> {
                        String name = field(p,"name",80);
                        if (!rows(c,"SELECT id FROM budgets WHERE name=?",name).isEmpty()) throw new Problem(409,"Budget name already exists");
                        update(c,"INSERT INTO budgets(id,name,ceiling) VALUES(?,?,?)",id,name,number(p,"amount"));
                        note = name;
                    }
                    case "submit" -> {
                        String budget = field(p,"budget",64);
                        if (rows(c,"SELECT id FROM budgets WHERE id=?",budget).isEmpty()) throw new Problem(404,"Budget not found");
                        note = field(p,"title",160);
                        update(c,"INSERT INTO requests VALUES(?,?,?,?,?,'PENDING',1)",id,budget,note,actor,number(p,"amount"));
                    }
                    case "approve", "reject", "withdraw" -> {
                        id = field(p,"id",64);
                        var matches = rows(c,"SELECT * FROM requests WHERE id=?",id);
                        if (matches.isEmpty()) throw new Problem(404,"Request not found");
                        var req = matches.get(0);
                        if (!"PENDING".equals(req.get("status")) || number(p,"version") != ((Number)req.get("version")).longValue())
                            throw new Problem(409,"Request changed. Refresh and review it again.");
                        boolean owner = actor.equalsIgnoreCase((String)req.get("requester"));
                        if (action.equals("withdraw") != owner) throw new Problem(403,"Use a different reviewer for decisions. Only the requester can withdraw.");
                        if (action.equals("approve") && update(c,"UPDATE budgets SET spent=spent+? WHERE id=? AND ceiling-spent>=?",req.get("amount"),req.get("budget"),req.get("amount"))!=1)
                            throw new Problem(409,"Insufficient available budget");
                        String state = switch(action) {case "approve" -> "APPROVED"; case "reject" -> "REJECTED"; default -> "WITHDRAWN";};
                        update(c,"UPDATE requests SET status=?, version=version+1 WHERE id=?",state,id);
                        note = field(p,"note",240);
                    }
                    default -> throw new Problem(400,"Unknown action");
                }
                update(c,"INSERT INTO history(entity,actor,action,note) VALUES(?,?,?,?)",id,actor,action,note);
                update(c,"INSERT INTO receipts VALUES(?,?,?)",token,signature,id);
                tx.execute("COMMIT");
                return id;
            } catch (Exception e) { tx.execute("ROLLBACK"); throw e; }
        }
    }
}
