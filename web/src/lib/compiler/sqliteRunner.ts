import type { Database, SqlJsConfig, SqlJsStatic } from "sql.js";

export interface SqliteTableInfo {
  name: string;
  columns: string[];
  rowCount: number;
}

export interface SqliteQueryResult {
  sql: string;
  columns: string[];
  rows: Array<Array<string | number | null>>;
  rowCount: number;
}

export interface SqliteVerificationResult {
  ok: boolean;
  tablesCreated: string[];
  tableDetails: SqliteTableInfo[];
  statementsExecuted: number;
  executionMs: number;
  queryResult: SqliteQueryResult | null;
  queryError: string | null;
  error: string | null;
}

type SqlJsInitializer = (config?: SqlJsConfig) => Promise<SqlJsStatic>;

let sqlJsModulePromise: Promise<SqlJsStatic> | null = null;

async function loadSqlJs(): Promise<SqlJsStatic> {
  if (typeof window === "undefined") {
    throw new Error("SQLite WASM verification requires a browser runtime.");
  }

  if (!sqlJsModulePromise) {
    sqlJsModulePromise = (async () => {
      const imported = await import("sql.js");
      const initFn: SqlJsInitializer =
        typeof imported.default === "function"
          ? imported.default
          : (imported as unknown as SqlJsInitializer);

      return initFn({
        locateFile: () => "/sql-wasm.wasm",
      });
    })().catch((error: unknown) => {
      sqlJsModulePromise = null;
      throw error;
    });
  }

  return sqlJsModulePromise;
}

function quoteSqliteIdentifier(identifier: string): string {
  return `"${identifier.replace(/"/g, '""')}"`;
}

/**
 * Splits SQL text into individual statements while ignoring semicolons inside
 * string literals, quoted identifiers, and `--` / `/* ... * /` comments.
 */
function splitSqlStatements(sql: string): string[] {
  const statements: string[] = [];
  let current = "";
  let inSingleQuote = false;
  let inDoubleQuote = false;
  let inLineComment = false;
  let inBlockComment = false;

  for (let i = 0; i < sql.length; i++) {
    const ch = sql[i];
    const next = sql[i + 1];

    if (inLineComment) {
      if (ch === "\n") {
        inLineComment = false;
      }
      continue;
    }

    if (inBlockComment) {
      if (ch === "*" && next === "/") {
        inBlockComment = false;
        i++;
      }
      continue;
    }

    if (inSingleQuote) {
      current += ch;
      if (ch === "'" && next === "'") {
        current += next;
        i++;
      } else if (ch === "'") {
        inSingleQuote = false;
      }
      continue;
    }

    if (inDoubleQuote) {
      current += ch;
      if (ch === '"' && next === '"') {
        current += next;
        i++;
      } else if (ch === '"') {
        inDoubleQuote = false;
      }
      continue;
    }

    if (ch === "-" && next === "-") {
      inLineComment = true;
      i++;
      continue;
    }

    if (ch === "/" && next === "*") {
      inBlockComment = true;
      i++;
      continue;
    }

    if (ch === "'") {
      inSingleQuote = true;
      current += ch;
      continue;
    }

    if (ch === '"') {
      inDoubleQuote = true;
      current += ch;
      continue;
    }

    if (ch === ";") {
      const trimmed = current.trim();
      if (trimmed.length > 0) {
        statements.push(trimmed);
      }
      current = "";
      continue;
    }

    current += ch;
  }

  const tail = current.trim();
  if (tail.length > 0) {
    statements.push(tail);
  }

  return statements;
}

function normalizeCellValue(val: unknown): string | number | null {
  if (val === null || val === undefined) {
    return null;
  }
  if (typeof val === "number") {
    return Number.isFinite(val) ? val : String(val);
  }
  if (typeof val === "string") {
    return val;
  }
  if (val instanceof Uint8Array) {
    return `<BLOB ${val.byteLength}B>`;
  }
  return String(val);
}

/**
 * Executes SQLite DDL (and optional `INSERT` + `SELECT` sampleQuerySql) inside a fresh
 * in-browser `sql.js` WebAssembly database (`/sql-wasm.wasm`), inspects `sqlite_master`,
 * and returns populated verification query results.
 */
export async function verifySqlDdl(
  sqlDdl: string,
  sampleQuerySql?: string,
): Promise<SqliteVerificationResult> {
  const trimmed = sqlDdl.trim();
  if (!trimmed) {
    return {
      ok: false,
      tablesCreated: [],
      tableDetails: [],
      statementsExecuted: 0,
      executionMs: 0,
      queryResult: null,
      queryError: null,
      error: "No SQL DDL statements provided.",
    };
  }

  const startedAt =
    typeof performance !== "undefined" ? performance.now() : Date.now();
  let db: Database | null = null;
  let statementsExecuted = 0;
  let queryResult: SqliteQueryResult | null = null;
  let queryError: string | null = null;

  try {
    const SQL = await loadSqlJs();
    db = new SQL.Database();

    db.run("PRAGMA foreign_keys = ON;");
    statementsExecuted++;

    const ddlStatements = splitSqlStatements(trimmed);
    for (const stmt of ddlStatements) {
      db.run(`${stmt};`);
      statementsExecuted++;
    }

    const trimmedSampleSql = sampleQuerySql?.trim() ?? "";
    if (trimmedSampleSql.length > 0) {
      try {
        const sampleStatements = splitSqlStatements(trimmedSampleSql);
        let lastSelectSql = "";
        let lastColumns: string[] = [];
        let lastRows: Array<Array<string | number | null>> = [];

        for (const stmt of sampleStatements) {
          const results = db.exec(`${stmt};`);
          statementsExecuted++;
          if (results.length > 0) {
            const last = results[results.length - 1];
            lastSelectSql = stmt;
            lastColumns = last.columns;
            lastRows = last.values.map((row) => row.map(normalizeCellValue));
          }
        }

        if (lastColumns.length > 0) {
          queryResult = {
            sql: lastSelectSql,
            columns: lastColumns,
            rows: lastRows,
            rowCount: lastRows.length,
          };
        }
      } catch (qErr: unknown) {
        queryError =
          qErr instanceof Error
            ? qErr.message
            : "Seed/verification SQL query execution failed.";
      }
    }

    const masterResult = db.exec(
      "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY rowid ASC;",
    );
    statementsExecuted++;

    const tablesCreated: string[] = [];
    if (masterResult.length > 0) {
      for (const row of masterResult[0].values) {
        if (typeof row[0] === "string") {
          tablesCreated.push(row[0]);
        }
      }
    }

    const tableDetails: SqliteTableInfo[] = [];
    for (const tableName of tablesCreated) {
      const quoted = quoteSqliteIdentifier(tableName);
      const infoResult = db.exec(`PRAGMA table_info(${quoted});`);
      statementsExecuted++;

      const columns: string[] = [];
      if (infoResult.length > 0) {
        const nameColIdx = infoResult[0].columns.indexOf("name");
        const resolvedIdx = nameColIdx >= 0 ? nameColIdx : 1;
        for (const row of infoResult[0].values) {
          const colName = row[resolvedIdx];
          if (typeof colName === "string") {
            columns.push(colName);
          }
        }
      }

      const countResult = db.exec(`SELECT COUNT(*) FROM ${quoted};`);
      statementsExecuted++;
      const rawCount = countResult[0]?.values[0]?.[0];
      const rowCount = typeof rawCount === "number" ? rawCount : 0;

      tableDetails.push({
        name: tableName,
        columns,
        rowCount,
      });
    }

    const integrityResult = db.exec("PRAGMA integrity_check;");
    statementsExecuted++;
    const integrityStatus = integrityResult[0]?.values[0]?.[0];
    if (integrityStatus !== "ok") {
      throw new Error(
        `SQLite integrity_check failed: ${String(integrityStatus ?? "unknown")}`,
      );
    }

    const finishedAt =
      typeof performance !== "undefined" ? performance.now() : Date.now();

    return {
      ok: true,
      tablesCreated,
      tableDetails,
      statementsExecuted,
      executionMs: Math.max(0, Number((finishedAt - startedAt).toFixed(2))),
      queryResult,
      queryError,
      error: null,
    };
  } catch (error: unknown) {
    const finishedAt =
      typeof performance !== "undefined" ? performance.now() : Date.now();
    const message =
      error instanceof Error ? error.message : "Unknown SQLite execution error.";

    return {
      ok: false,
      tablesCreated: [],
      tableDetails: [],
      statementsExecuted,
      executionMs: Math.max(0, Number((finishedAt - startedAt).toFixed(2))),
      queryResult: null,
      queryError,
      error: message,
    };
  } finally {
    if (db) {
      db.close();
    }
  }
}
