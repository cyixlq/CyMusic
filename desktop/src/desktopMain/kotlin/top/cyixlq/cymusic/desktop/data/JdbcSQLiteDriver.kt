package top.cyixlq.cymusic.desktop.data

import androidx.sqlite.SQLITE_DATA_BLOB
import androidx.sqlite.SQLITE_DATA_FLOAT
import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_NULL
import androidx.sqlite.SQLITE_DATA_TEXT
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.throwSQLiteException
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException

/**
 * 基于 xerial `sqlite-jdbc` 的 [SQLiteDriver]，桌面端三平台共用。
 *
 * ## 为什么不用 androidx 的 BundledSQLiteDriver
 *
 * `androidx.sqlite:sqlite-bundled-jvm` 从 2.7.1 到 2.8.0-alpha04 都只打包了
 * linux_arm64 / linux_x64 / osx_arm64 / windows_x64 四份原生库，**没有 osx_x64**。
 * Intel Mac 上 [androidx.sqlite.driver.bundled.BundledSQLiteDriver] 一初始化就抛
 * `Cannot find a suitable SQLite binary for mac os x | x86_64`，Room 连库都建不出来——
 * 创建歌单、导入歌单、我的页面加载、本地扫描会**一起**失效（因为它们共用同一个库）。
 *
 * xerial 的 jar 里有 `org/sqlite/native/Mac/x86_64`，四个平台全覆盖；
 * 而且这段适配是纯 Kotlin/JVM，三个平台跑的是同一份代码，不存在「某端换了驱动」的分叉。
 *
 * ## 索引基准（最容易写错的地方）
 *
 * androidx 的契约是 **bind 1 基、get 0 基**；JDBC 的 `PreparedStatement` 参数是 1 基、
 * `ResultSet` 列也是 1 基。所以 bind 直接透传，get 要 `+1`。
 *
 * ## step() 的语义
 *
 * 契约是「首次调用才真正执行语句」，之后每次推进一行；没有结果集的语句
 * （INSERT/UPDATE/DDL）返回 false。JDBC 对应 `PreparedStatement.execute()` +
 * `ResultSet.next()`，语义一致。
 */
internal class JdbcSQLiteDriver : SQLiteDriver {

    override fun open(fileName: String): SQLiteConnection {
        // Room 的 inMemoryDatabaseBuilder 传进来的是 ":memory:"，
        // 拼成 jdbc:sqlite::memory: 才是内存库而不是建了个叫 :memory: 的文件。
        val url =
            if (fileName.isEmpty() || fileName == ":memory:") "jdbc:sqlite::memory:"
            else "jdbc:sqlite:$fileName"
        return JdbcSQLiteConnection(guard { DriverManager.getConnection(url) })
    }
}

/** 把 JDBC 的 [SQLException] 转成 Room 认的 [androidx.sqlite.SQLiteException]。 */
private inline fun <T> guard(block: () -> T): T =
    try {
        block()
    } catch (e: SQLException) {
        throwSQLiteException(e.errorCode, e.message)
    }

/**
 * 关闭类操作：失败也吞掉。androidx 的契约是「对已关闭的资源再 close 是 no-op」，
 * 而且关闭失败不该打断 Room 正在跑的事务。
 */
private inline fun quietly(block: () -> Unit) {
    try {
        block()
    } catch (_: Exception) {
        // 故意忽略
    }
}

private class JdbcSQLiteConnection(private val connection: Connection) : SQLiteConnection {

    /**
     * 事务嵌套深度。androidx 的 [SQLiteConnection.inTransaction] 默认是
     * **抛 NotImplementedError**，必须自己实现，Room 的事务校验会调它。
     *
     * 不能用 JDBC 的 `autoCommit` 判断：xerial 只在 `setAutoCommit()` 时改那个标志，
     * Room 是用裸 SQL 发 `BEGIN`/`COMMIT` 的，标志不会跟着变。
     */
    private var transactionDepth = 0

    override fun prepare(sql: String): SQLiteStatement =
        JdbcSQLiteStatement(this, sql, guard { connection.prepareStatement(sql) })

    override fun inTransaction(): Boolean = transactionDepth > 0

    /** 语句真正执行时按 SQL 首词更新深度（prepare ≠ execute，所以挂在 step 上）。 */
    fun noteExecution(sql: String) {
        val head = sql.trim().takeWhile { !it.isWhitespace() && it != '(' }.uppercase()
        when {
            head == "BEGIN" -> transactionDepth++
            head == "COMMIT" || head == "END" || head == "ROLLBACK" ->
                transactionDepth = (transactionDepth - 1).coerceAtLeast(0)
            // SAVEPOINT / RELEASE / ROLLBACK TO 不改深度：外层 BEGIN 已经把它算进去了。
        }
    }

    override fun close() {
        quietly { connection.close() }
    }
}

private class JdbcSQLiteStatement(
    private val owner: JdbcSQLiteConnection,
    private val sql: String,
    private val statement: PreparedStatement,
) : SQLiteStatement {

    /** 已执行过一次、可以再执行（`reset()` 之后回到 false）。 */
    private var executed = false

    /** 当前是否有可读的行——`getColumnType` 在没有行时要退回用元数据。 */
    private var hasRow = false

    private var resultSet: ResultSet? = null

    // ---------------------------------------------------------------- bind（1 基，透传）

    override fun bindBlob(index: Int, value: ByteArray) {
        guard { statement.setBytes(index, value) }
    }

    override fun bindDouble(index: Int, value: Double) {
        guard { statement.setDouble(index, value) }
    }

    override fun bindLong(index: Int, value: Long) {
        guard { statement.setLong(index, value) }
    }

    override fun bindText(index: Int, value: String) {
        guard { statement.setString(index, value) }
    }

    override fun bindNull(index: Int) {
        // xerial 的 setNull 忽略第二个参数，传 Types.NULL 即可。
        guard { statement.setNull(index, java.sql.Types.NULL) }
    }

    // ---------------------------------------------------------------- get（0 基 → JDBC +1）

    private fun row(): ResultSet =
        resultSet ?: noRow("没有可读的行：请先调用 step() 并拿到 true")

    /**
     * 取列元数据用。**Room 在 step() 之前就要列名**（先建列索引、再逐行读），
     * 而 JDBC 的 ResultSetMetaData 要执行过才有，所以这里先把语句跑起来。
     * 跑过之后 `executed` 已置位，后面正常的 step() 只会推进行，不会重复执行。
     */
    private fun ensureResultSet(): ResultSet {
        resultSet?.let { return it }
        if (!executed) {
            val hasResultSet = statement.execute()
            executed = true
            if (hasResultSet) resultSet = statement.resultSet
            owner.noteExecution(sql)
        }
        return resultSet ?: noRow("该语句没有结果集，读不到列元数据")
    }

    override fun getBlob(index: Int): ByteArray = guard { row().getBytes(index + 1) }

    override fun getDouble(index: Int): Double = guard { row().getDouble(index + 1) }

    override fun getLong(index: Int): Long = guard { row().getLong(index + 1) }

    override fun getText(index: Int): String = guard { row().getString(index + 1) }

    override fun isNull(index: Int): Boolean = guard { row().getObject(index + 1) == null }

    override fun getColumnCount(): Int = guard { ensureResultSet().metaData.columnCount }

    override fun getColumnName(index: Int): String =
        guard { ensureResultSet().metaData.getColumnLabel(index + 1) }

    /**
     * Room 用它决定该调哪个 `get*`。**当前行上取实际值来判断最准**——xerial 对
     * SQLite 的 INTEGER/REAL/TEXT/BLOB 分别回 Long/Double/String/ByteArray。
     * 还没有当前行时退回结果集元数据，避免在这里抛异常打断 Room 的列映射。
     */
    override fun getColumnType(index: Int): Int {
        if (hasRow) {
            val value = guard { row().getObject(index + 1) } ?: return SQLITE_DATA_NULL
            return when (value) {
                is ByteArray -> SQLITE_DATA_BLOB
                is String -> SQLITE_DATA_TEXT
                is Double, is Float -> SQLITE_DATA_FLOAT
                is Boolean -> SQLITE_DATA_INTEGER
                is Number -> SQLITE_DATA_INTEGER
                else -> SQLITE_DATA_TEXT
            }
        }
        val meta = runCatching { ensureResultSet().metaData }.getOrNull() ?: return SQLITE_DATA_NULL
        return guard { mapSqlType(meta.getColumnType(index + 1)) }
    }

    // ---------------------------------------------------------------- 执行控制

    override fun step(): Boolean = guard {
        if (!executed) {
            // 先置位再读 resultSet：execute() 抛错时 executed 必须保持 false，
            // 否则下一次 step() 会跳过执行、直接去推进一个不存在的 ResultSet。
            val hasResultSet = statement.execute()
            executed = true
            if (hasResultSet) resultSet = statement.resultSet
            owner.noteExecution(sql)
        }
        val rs = resultSet
        if (rs == null) {
            // 没有结果集（INSERT / UPDATE / DDL）：执行完就结束，与 SQLite 的 step 一致。
            hasRow = false
            return false
        }
        val more = rs.next()
        hasRow = more
        more
    }

    /** 回到「未执行」状态，绑定的参数保留——与 androidx 的契约一致。 */
    override fun reset() {
        closeResultSet()
        executed = false
        hasRow = false
    }

    override fun clearBindings() {
        guard { statement.clearParameters() }
    }

    override fun close() {
        closeResultSet()
        quietly { statement.close() }
    }

    private fun closeResultSet() {
        quietly { resultSet?.close() }
        resultSet = null
        hasRow = false
    }

    private fun noRow(message: String): Nothing = throwSQLiteException(0, message)
}

/** JDBC 的 `java.sql.Types` → androidx 的 `SQLITE_DATA_*`。 */
private fun mapSqlType(sqlType: Int): Int =
    when (sqlType) {
        java.sql.Types.BIT,
        java.sql.Types.TINYINT,
        java.sql.Types.SMALLINT,
        java.sql.Types.INTEGER,
        java.sql.Types.BIGINT,
        java.sql.Types.BOOLEAN,
        -> SQLITE_DATA_INTEGER
        java.sql.Types.FLOAT,
        java.sql.Types.REAL,
        java.sql.Types.DOUBLE,
        java.sql.Types.DECIMAL,
        java.sql.Types.NUMERIC,
        -> SQLITE_DATA_FLOAT
        java.sql.Types.BINARY,
        java.sql.Types.VARBINARY,
        java.sql.Types.LONGVARBINARY,
        java.sql.Types.BLOB,
        -> SQLITE_DATA_BLOB
        java.sql.Types.NULL -> SQLITE_DATA_NULL
        else -> SQLITE_DATA_TEXT
    }
