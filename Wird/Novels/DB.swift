import Foundation
import SQLite3
import Security

/// Novels, chapters and their text live in one SQLite file (Application Support/Wird/novels.sqlite),
/// next to the older state.json that still holds the paper books and the notebook.
final class DB {
    static let shared = DB()

    private var handle: OpaquePointer?
    private let lock = NSRecursiveLock()
    private static let transient = unsafeBitCast(-1, to: sqlite3_destructor_type.self)

    private init() {
        let fm = FileManager.default
        let dir = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("Wird", isDirectory: true)
        try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        let path = dir.appendingPathComponent("novels.sqlite").path
        if sqlite3_open_v2(path, &handle, SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE | SQLITE_OPEN_FULLMUTEX, nil) != SQLITE_OK {
            handle = nil
        }
        run("PRAGMA journal_mode=WAL")
        run("PRAGMA foreign_keys=ON")
        migrate()
    }

    private func migrate() {
        let v = Int(query("PRAGMA user_version").first?["user_version"] as? Int64 ?? 0)
        if v < 1 {
            run("""
            CREATE TABLE IF NOT EXISTS novels(
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              source TEXT NOT NULL, url TEXT NOT NULL UNIQUE, title TEXT NOT NULL,
              author TEXT, cover TEXT, summary TEXT, status TEXT,
              total INTEGER DEFAULT 0, added REAL, updated REAL, opened REAL,
              cur_chapter INTEGER, cur_p INTEGER DEFAULT 0, cur_o REAL DEFAULT 0)
            """)
            run("""
            CREATE TABLE IF NOT EXISTS chapters(
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              novel INTEGER NOT NULL REFERENCES novels(id) ON DELETE CASCADE,
              idx INTEGER NOT NULL, num TEXT, title TEXT, url TEXT NOT NULL, volume TEXT, date TEXT,
              read INTEGER DEFAULT 0, words INTEGER DEFAULT 0,
              UNIQUE(novel, url))
            """)
            run("CREATE INDEX IF NOT EXISTS chapters_order ON chapters(novel, idx)")
            run("""
            CREATE TABLE IF NOT EXISTS texts(
              chapter INTEGER PRIMARY KEY REFERENCES chapters(id) ON DELETE CASCADE,
              title TEXT, paras TEXT NOT NULL, removed INTEGER DEFAULT 0, kept INTEGER DEFAULT 0, fetched REAL)
            """)
            run("CREATE TABLE IF NOT EXISTS kv(k TEXT PRIMARY KEY, v TEXT)")
            run("PRAGMA user_version=1")
        }
        if v < 2 {
            // the Jalees book this novel is (its id in the library), and what the site says about it
            run("ALTER TABLE novels ADD COLUMN book TEXT")
            run("ALTER TABLE novels ADD COLUMN translator TEXT")
            run("ALTER TABLE novels ADD COLUMN genres TEXT")
            run("PRAGMA user_version=2")
        }
        if v < 3 {
            // where you stopped inside each chapter, so going back to one returns there
            run("ALTER TABLE chapters ADD COLUMN pos_p INTEGER DEFAULT 0")
            run("ALTER TABLE chapters ADD COLUMN pos_o REAL DEFAULT 0")
            run("PRAGMA user_version=3")
        }
        if v < 4 {
            // every chapter opened, for the «السجل» tab
            run("CREATE TABLE IF NOT EXISTS history(id INTEGER PRIMARY KEY, novel INTEGER, chapter INTEGER, at REAL)")
            run("CREATE INDEX IF NOT EXISTS history_at ON history(at)")
            run("PRAGMA user_version=4")
        }
        if v < 5 {
            // when a chapter arrived after the novel was added: the «التحديثات» tab lists these
            run("ALTER TABLE chapters ADD COLUMN found REAL")
            run("PRAGMA user_version=5")
        }
        if v < 6 {
            // comments kept on the phone (with downloads, and whenever they are read)
            run("CREATE TABLE IF NOT EXISTS comments(chapter INTEGER PRIMARY KEY, json TEXT NOT NULL, total INTEGER DEFAULT 0, at REAL)")
            // each commenter's number in a novel, so «قارئ 3» is the same person from the first chapter to the last
            run("CREATE TABLE IF NOT EXISTS commenters(novel INTEGER NOT NULL, author TEXT NOT NULL, n INTEGER NOT NULL, PRIMARY KEY(novel, author))")
            run("PRAGMA user_version=6")
        }
        if v < 7 {
            // chapters the site keeps for subscribers (a lock in the list, س26), and a novel's backup sources (س29)
            run("ALTER TABLE chapters ADD COLUMN locked INTEGER DEFAULT 0")
            run("CREATE TABLE IF NOT EXISTS mirrors(novel INTEGER NOT NULL, source TEXT NOT NULL, url TEXT NOT NULL, PRIMARY KEY(novel, url))")
            run("PRAGMA user_version=7")
        }
        if v < 8 {
            // the lines a site draws between scenes, beside the text (NULL: a copy saved before Jalees read them)
            run("ALTER TABLE texts ADD COLUMN breaks TEXT")
            let moved = linesOutOfTexts()
            if !moved.isEmpty {
                set("lines.moved", Self.json(Dictionary(uniqueKeysWithValues: moved.map { (String($0.key), $0.value) })))
            }
            run("PRAGMA user_version=8")
        }
        if v < 9 {
            // how long each chapter was really read (ReadingClock), for the history and the chapter's end
            run("ALTER TABLE history ADD COLUMN secs REAL DEFAULT 0")
            run("CREATE INDEX IF NOT EXISTS history_chapter ON history(chapter)")
            run("PRAGMA user_version=9")
        }
        if v < 10 {
            // Jalees's translation (Translation.swift): a chapter's, beside its own text, and each novel's glossary
            run("""
            CREATE TABLE IF NOT EXISTS translations(
              chapter INTEGER PRIMARY KEY REFERENCES chapters(id) ON DELETE CASCADE,
              title TEXT, paras TEXT NOT NULL, breaks TEXT, mode TEXT, at REAL)
            """)
            run("CREATE TABLE IF NOT EXISTS terms(novel INTEGER NOT NULL, s TEXT NOT NULL COLLATE NOCASE, t TEXT NOT NULL, k TEXT, g TEXT, mine INTEGER DEFAULT 0, PRIMARY KEY(novel, s))")
            run("PRAGMA user_version=10")
        }
        if v < 11 {
            // how each novel's names are said aloud (Says.swift)
            run("CREATE TABLE IF NOT EXISTS says(novel INTEGER NOT NULL, name TEXT NOT NULL, say TEXT NOT NULL, mine INTEGER DEFAULT 0, PRIMARY KEY(novel, name))")
            run("PRAGMA user_version=11")
        }
    }

    // MARK: statements

    private func bind(_ st: OpaquePointer?, _ args: [Any?]) {
        for (i, a) in args.enumerated() {
            let n = Int32(i + 1)
            switch a {
            case nil: sqlite3_bind_null(st, n)
            case let v as Int: sqlite3_bind_int64(st, n, Int64(v))
            case let v as Int64: sqlite3_bind_int64(st, n, v)
            case let v as Bool: sqlite3_bind_int64(st, n, v ? 1 : 0)
            case let v as Double: sqlite3_bind_double(st, n, v)
            case let v as String: sqlite3_bind_text(st, n, v, -1, DB.transient)
            case let v as Data:
                _ = v.withUnsafeBytes { sqlite3_bind_blob(st, n, $0.baseAddress, Int32(v.count), DB.transient) }
            default: sqlite3_bind_text(st, n, String(describing: a!), -1, DB.transient)
            }
        }
    }

    /// Runs one statement; returns the id of the row it inserted (0 when it inserted none).
    @discardableResult
    func run(_ sql: String, _ args: [Any?] = []) -> Int64 {
        lock.lock(); defer { lock.unlock() }
        guard let db = handle else { return 0 }
        var st: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &st, nil) == SQLITE_OK else {
            NSLog("jalees db: %@ — %@", String(cString: sqlite3_errmsg(db)), sql)
            return 0
        }
        defer { sqlite3_finalize(st) }
        bind(st, args)
        var rc = sqlite3_step(st)
        while rc == SQLITE_ROW { rc = sqlite3_step(st) }
        // a failed statement (a duplicate address) gives 0, not the id of some earlier insert
        if rc != SQLITE_DONE { NSLog("jalees db: %@ — %@", String(cString: sqlite3_errmsg(db)), sql); return 0 }
        return sqlite3_last_insert_rowid(db)
    }

    /// Rows as dictionaries: Int64, Double, String or Data values; NULL columns are left out.
    func query(_ sql: String, _ args: [Any?] = []) -> [[String: Any]] {
        lock.lock(); defer { lock.unlock() }
        guard let db = handle else { return [] }
        return select(db, sql, args)
    }

    private var reader: OpaquePointer?
    private let readLock = NSLock()

    /// Like `query`, on a second connection of its own: a long search through every saved chapter does not hold the
    /// main lock, so the screens keep reading and writing meanwhile (WAL lets a reader and the writer work together).
    func queryAside(_ sql: String, _ args: [Any?] = []) -> [[String: Any]] {
        readLock.lock(); defer { readLock.unlock() }
        if reader == nil {
            let path = (FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
                .appendingPathComponent("Wird", isDirectory: true).appendingPathComponent("novels.sqlite")).path
            var h: OpaquePointer?
            // opened for reading and writing (not read-only) because a WAL file needs its shared-memory file; it only selects
            if sqlite3_open_v2(path, &h, SQLITE_OPEN_READWRITE | SQLITE_OPEN_FULLMUTEX, nil) == SQLITE_OK {
                sqlite3_exec(h, "PRAGMA query_only=ON", nil, nil, nil)
                reader = h
            } else {
                sqlite3_close(h)
            }
        }
        guard let r = reader else { return query(sql, args) }
        return select(r, sql, args)
    }

    private func select(_ db: OpaquePointer, _ sql: String, _ args: [Any?]) -> [[String: Any]] {
        var st: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &st, nil) == SQLITE_OK else {
            NSLog("jalees db: %@ — %@", String(cString: sqlite3_errmsg(db)), sql)
            return []
        }
        defer { sqlite3_finalize(st) }
        bind(st, args)
        var rows: [[String: Any]] = []
        let n = sqlite3_column_count(st)
        while sqlite3_step(st) == SQLITE_ROW {
            var row: [String: Any] = [:]
            for i in 0..<n {
                let name = String(cString: sqlite3_column_name(st, i))
                switch sqlite3_column_type(st, i) {
                case SQLITE_INTEGER: row[name] = sqlite3_column_int64(st, i)
                case SQLITE_FLOAT: row[name] = sqlite3_column_double(st, i)
                case SQLITE_TEXT:
                    if let c = sqlite3_column_text(st, i) { row[name] = String(cString: c) }
                case SQLITE_BLOB:
                    if let b = sqlite3_column_blob(st, i) { row[name] = Data(bytes: b, count: Int(sqlite3_column_bytes(st, i))) }
                default: break
                }
            }
            rows.append(row)
        }
        return rows
    }

    /// Everything inside `body` is written together, or not at all.
    func transaction(_ body: () -> Void) {
        lock.lock(); defer { lock.unlock() }
        run("BEGIN")
        body()
        run("COMMIT")
    }

    // MARK: small settings

    func get(_ key: String) -> String? { query("SELECT v FROM kv WHERE k=?", [key]).first?["v"] as? String }
    func set(_ key: String, _ value: String?) {
        if let v = value { run("INSERT INTO kv(k,v) VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v", [key, v]) }
        else { run("DELETE FROM kv WHERE k=?", [key]) }
    }
}

/// Secrets (the server's token, the Gemini keys) live in the Keychain, not in the database file: the file is copied
/// into backups and device exports, the Keychain is not (and this one stays on this phone only).
enum Secrets {
    static let service = "com.abdullah.wird.reader"

    private static func query(_ account: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: account]
    }

    static func get(_ account: String) -> String? {
        var q = query(account)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: AnyObject?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let d = out as? Data else { return nil }
        return String(data: d, encoding: .utf8)
    }

    /// Saves the value (nil removes it). False when the Keychain refused.
    @discardableResult
    static func set(_ account: String, _ value: String?) -> Bool {
        guard let value = value else {
            let s = SecItemDelete(query(account) as CFDictionary)
            return s == errSecSuccess || s == errSecItemNotFound
        }
        let data = Data(value.utf8)
        let have = SecItemUpdate(query(account) as CFDictionary, [kSecValueData as String: data] as CFDictionary)
        if have == errSecSuccess { return true }
        var add = query(account)
        add[kSecValueData as String] = data
        add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        return SecItemAdd(add as CFDictionary, nil) == errSecSuccess
    }

    /// The secret; an older copy still in the database (`kv`) moves to the Keychain on its first read, and goes from the database.
    static func read(_ account: String, kv key: String) -> String? {
        if let v = get(account) {
            if DB.shared.get(key) != nil { DB.shared.set(key, nil) }
            return v
        }
        guard let old = DB.shared.get(key), !old.isEmpty else { return nil }
        // only removed from the database when the Keychain really has it now
        if set(account, old) { DB.shared.set(key, nil) }
        return old
    }
}

extension Dictionary where Key == String, Value == Any {
    func int(_ k: String) -> Int { Int(self[k] as? Int64 ?? 0) }
    func str(_ k: String) -> String { self[k] as? String ?? "" }
    func dbl(_ k: String) -> Double { (self[k] as? Double) ?? Double(self[k] as? Int64 ?? 0) }
}
