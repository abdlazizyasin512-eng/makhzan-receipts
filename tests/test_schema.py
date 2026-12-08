"""يختبر ملفات الترحيل على محرك SQLite الحقيقي: قيود الأرقام وحماية السجل."""
import sqlite3, pathlib, pytest

DIR = pathlib.Path(__file__).parent.parent / "data/src/main/sqldelight/makhzan/db"
SCHEMA = "".join(p.read_text(encoding="utf-8") for p in sorted(DIR.glob("*.sqm"), key=lambda p: int(p.stem)))

@pytest.fixture
def db():
    c = sqlite3.connect(":memory:", isolation_level=None)
    c.execute("PRAGMA foreign_keys=ON"); c.execute("PRAGMA recursive_triggers=ON")
    c.executescript(SCHEMA)
    c.execute("INSERT INTO users VALUES('u','مدير','MANAGER','h','s',1)")
    c.execute("INSERT INTO suppliers VALUES('s1','أ','ا',1)")
    c.execute("INSERT INTO suppliers VALUES('s2','ب','ب',1)")
    item(c, "i1", "001")
    return c

def item(c, i, code, temp=0):
    c.execute("INSERT INTO items(id,code,name,name_norm,is_temporary,updated_at) VALUES(?,?,?,?,?,0)", (i, code, "صنف", "صنف", temp))

def receipt(c, r="r1", at=100):
    c.execute("INSERT INTO receipts(id,number,occurred_at,created_at,created_by) VALUES(?,?,?,?,'u')", (r, r, at, at))

def line(c, l="l1", r="r1", s="s1", qty=3000, content=24000, total=72000, i="i1"):
    unit = None if content is None else "حبة"
    c.execute("INSERT INTO receipt_lines VALUES(?,?,?,?,'001','صنف',0,'أ','كرتون',?,?,?,?,NULL,NULL)",
              (l, r, i, s, qty, content, unit, total))

def post(c, r="r1"): c.execute("UPDATE receipts SET status='POSTED',posted_at=500,posted_by='u' WHERE id=?", (r,))
def void(c): c.execute("UPDATE receipts SET status='VOIDED',voided_at=900,voided_by='u',void_reason='خطأ' WHERE id='r1'")

def fails(c, sql, match=None):
    with pytest.raises(sqlite3.DatabaseError, match=match):
        c.execute(sql)

@pytest.fixture
def posted(db):
    receipt(db); line(db); line(db, "l2", s="s2", content=None, total=None); post(db)
    return db

def snapshot(c): return c.execute("SELECT group_concat(id||qty_milli||coalesce(total_milli,'-')) FROM receipt_lines ORDER BY id").fetchone()

def test_no_inventory_tables(db):
    names = {r[0] for r in db.execute("SELECT name FROM sqlite_master WHERE type='table'")}
    assert not names & {"stock_events", "count_lines", "balances"}

def test_line_total_math_enforced(db):
    receipt(db)
    with pytest.raises(sqlite3.IntegrityError): line(db, total=71000)
    with pytest.raises(sqlite3.IntegrityError): line(db, content=None, total=5)      # إجمالي بلا محتوى
    with pytest.raises(sqlite3.IntegrityError): line(db, qty=0, total=0)
    line(db, "ok", content=None, total=None)

def test_post_links_supplier_to_items(posted):
    assert posted.execute("SELECT supplier_id FROM item_suppliers ORDER BY 1").fetchall() == [("s1",), ("s2",)]

def test_posting_empty_receipt_rejected(db):
    receipt(db)
    with pytest.raises(sqlite3.DatabaseError, match="RECEIPT_EMPTY"): post(db)

def test_receipt_must_start_as_draft(db):
    fails(db, "INSERT INTO receipts(id,number,occurred_at,created_at,created_by,status) VALUES('x','x',1,1,'u','POSTED')", "START_DRAFT")

def test_draft_receipt_and_lines_are_editable(db):
    receipt(db); line(db)
    db.execute("DELETE FROM receipt_lines"); db.execute("DELETE FROM receipts")

def test_void_needs_reason(posted):
    with pytest.raises(sqlite3.IntegrityError): posted.execute("UPDATE receipts SET status='VOIDED',voided_at=1,voided_by='u',void_reason='  '")

@pytest.mark.parametrize("sql", [
    "UPDATE receipts SET occurred_at=1", "UPDATE receipts SET status='DRAFT'", "UPDATE receipts SET status='POSTED'",
    "DELETE FROM receipts", "UPDATE receipt_lines SET qty_milli=1", "DELETE FROM receipt_lines",
    "INSERT INTO receipt_lines SELECT 'new',receipt_id,item_id,supplier_id,item_code_snap,item_name_snap,temporary_snap,supplier_name_snap,unit_name,qty_milli,content_milli,content_unit,total_milli,NULL,NULL FROM receipt_lines LIMIT 1",
    "INSERT OR REPLACE INTO receipt_lines SELECT * FROM receipt_lines LIMIT 1",
    "DELETE FROM items",
])
def test_posted_receipts_are_protected(posted, sql):
    before = snapshot(posted)
    fails(posted, sql)
    assert snapshot(posted) == before

def test_voided_receipt_stays_frozen(posted):
    void(posted)
    fails(posted, "UPDATE receipts SET void_reason='غيره'", "RECEIPT_IMMUTABLE")
    fails(posted, "DELETE FROM receipts", "RECEIPT_IMMUTABLE")
    assert posted.execute("SELECT count(*) FROM receipt_lines").fetchone()[0] == 2

def test_catalog_update_keeps_snapshot(posted):
    posted.execute("UPDATE items SET name='جديد', code='002'")
    assert posted.execute("SELECT DISTINCT item_code_snap,item_name_snap FROM receipt_lines").fetchall() == [("001", "صنف")]

def test_failed_post_is_atomic(db):
    receipt(db); line(db)
    db.execute("CREATE TRIGGER boom AFTER INSERT ON item_suppliers\nBEGIN SELECT RAISE(ABORT,'BOOM'); END;")
    with pytest.raises(sqlite3.DatabaseError): post(db)
    assert db.execute("SELECT status FROM receipts").fetchone()[0] == "DRAFT"

def test_merge_rules(db):
    item(db, "t", "TMP-1", temp=1); item(db, "t2", "TMP-2", temp=1)
    fails(db, "UPDATE items SET merged_into_id='t2',merged_at=1,is_active=0 WHERE id='t'", "INVALID_MERGE_TARGET")
    fails(db, "UPDATE items SET merged_into_id='i1' WHERE id='t'")                      # يلزم إغلاقه وتاريخ الدمج
    db.execute("UPDATE items SET merged_into_id='i1',merged_at=1,is_active=0 WHERE id='t'")
    fails(db, "UPDATE items SET merged_into_id=NULL WHERE id='t'", "MERGE_IS_FINAL")
    fails(db, "UPDATE items SET merged_into_id='t2' WHERE id='t'", "MERGE_IS_FINAL")
    fails(db, "UPDATE items SET merged_into_id='i1',merged_at=1,is_active=0 WHERE id='i1'")   # صنف رسمي لا يُدمج

def test_shortage_report_lifecycle(db):
    db.execute("INSERT INTO shortage_reports(id,number,created_at,created_by) VALUES('r','n',1,'u')")
    fails(db, "UPDATE shortage_reports SET status='SUBMITTED',submitted_at=1,submitted_by='u'", "REPORT_EMPTY")
    db.execute("INSERT INTO shortage_lines VALUES('l','r',1,'i1','001','صنف',0,NULL)")
    db.execute("INSERT INTO shortage_parts VALUES('l','REMAINING',0,'حبة',0,NULL,NULL,NULL)")      # الصفر مسموح
    db.execute("INSERT INTO shortage_parts VALUES('l','REQUESTED',0,'كرتون',2000,24000,'حبة',48000)")
    fails(db, "INSERT INTO shortage_parts VALUES('l','REQUESTED',1,'حبة',0,NULL,NULL,NULL)")        # مطلوب صفر مرفوض
    fails(db, "INSERT INTO shortage_parts VALUES('l','REMAINING',1,'كرتون',1000,24000,'حبة',1)")    # حساب خاطئ
    db.execute("UPDATE shortage_reports SET status='SUBMITTED',submitted_at=2,submitted_by='u'")
    for sql in ["UPDATE shortage_reports SET number='x'", "DELETE FROM shortage_reports", "DELETE FROM shortage_lines",
                "UPDATE shortage_lines SET note='x'", "UPDATE shortage_parts SET qty_milli=5", "DELETE FROM shortage_parts",
                "INSERT INTO shortage_lines VALUES('l2','r',2,'i1','001','صنف',0,NULL)",
                "INSERT INTO shortage_parts VALUES('l','REMAINING',5,'عبوة',1,NULL,NULL,NULL)"]:
        fails(db, sql, "IMMUTABLE")

def test_one_line_per_item_in_a_report(db):
    db.execute("INSERT INTO shortage_reports(id,number,created_at,created_by) VALUES('r','n',1,'u')")
    db.execute("INSERT INTO shortage_lines VALUES('l','r',1,'i1','001','صنف',0,NULL)")
    fails(db, "INSERT INTO shortage_lines VALUES('l2','r',2,'i1','001','صنف',0,NULL)")

def test_submitted_report_links_supplier(db):
    db.execute("INSERT INTO shortage_reports(id,number,supplier_id,created_at,created_by) VALUES('r','n','s2',1,'u')")
    db.execute("INSERT INTO shortage_lines VALUES('l','r',1,'i1','001','صنف',0,NULL)")
    db.execute("UPDATE shortage_reports SET status='SUBMITTED',submitted_at=2,submitted_by='u'")
    assert db.execute("SELECT supplier_id FROM item_suppliers").fetchall() == [("s2",)]

def test_history_append_only(db):
    db.execute("INSERT INTO item_history(item_id,field,changed_at) VALUES('i1','name',1)")
    fails(db, "UPDATE item_history SET field='x'", "APPEND_ONLY"); fails(db, "DELETE FROM item_history", "APPEND_ONLY")

def test_unit_content_pairing(db):
    fails(db, "INSERT INTO item_units VALUES('i1','كرتون',24000,NULL)")
    fails(db, "INSERT INTO item_units VALUES('i1','كرتون',0,'حبة')")
    db.execute("INSERT INTO item_units VALUES('i1','كرتون',24000,'حبة')")
    db.execute("INSERT INTO item_units VALUES('i1','حبة',NULL,NULL)")

def test_foreign_keys_on(db):
    fails(db, "INSERT INTO receipts(id,number,occurred_at,created_at,created_by) VALUES('x','x',1,1,'nobody')")

def test_search_4500_items(db):
    for n in range(4500): item(db, f"x{n}", f"C{n}")
    assert db.execute("SELECT count(*) FROM items WHERE name_norm LIKE '%صنف%'").fetchone()[0] == 4501
