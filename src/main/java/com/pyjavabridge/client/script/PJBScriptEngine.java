package com.pyjavabridge.client.script;

import com.pyjavabridge.client.PjbClientMod;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import com.pyjavabridge.client.net.ClientPacketRouter;
import com.pyjavabridge.client.runtime.ClientRuntime;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Full PBScript implementation (lexer, parser, AST, interpreter).
 * This file provides a complete language runtime for PBScript v0.1
 * as defined in `script_lang.md` and `script_lang.enbf`.
 */
public final class PJBScriptEngine {
    private PJBScriptEngine() {}

    public static Map<String, Object> registerScript(ClientRuntime runtime, String name, String source, boolean autoStart, Map<String, Object> metadata) {
        String scriptName = (name == null || name.isBlank()) ? runtime.newHandle("script") : name;
        Map<String, Object> meta = metadata == null ? Map.of() : metadata;
        ClientRuntime.RegisteredScript script = new ClientRuntime.RegisteredScript(scriptName, source == null ? "" : source, meta, false);
        runtime.scripts().put(scriptName, script);

        try {
            String src = source == null ? "" : source;
            Lexer lexer = new Lexer(src);
            List<Token> tokens = lexer.lex();
            Parser parser = new Parser(tokens);
            Program program = parser.parseProgram();

            // Save compiled program in runtime state
            script.runtimeState().put("ast", program);
            // Use a non-null-friendly Map for globals (allow null values for script variables)
            script.runtimeState().put("globals", new LinkedHashMap<String, Object>());

            if (autoStart) script.setRunning(true);

            // Execute top-level statements (module initialization)
            Interpreter interp = new Interpreter(runtime, script);
            interp.execProgram(program);

            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "ok");
            out.put("script", scriptName);
            return out;
        } catch (ScriptException se) {
            String msg = se.getMessage();
            PjbClientMod.LOGGER.warn("Failed to register script: {}", msg);
            // Dump token stream for debugging parse failures
            try {
                Lexer dbgLexer = new Lexer(source == null ? "" : source);
                List<Token> dbgTokens = dbgLexer.lex();
                for (int ti = 0; ti < dbgTokens.size(); ti++) {
                    Token tk = dbgTokens.get(ti);
                    // limit verbose output to avoid spamming logs excessively
                    if (ti < 200 || tk.line >= 0) {
                        PjbClientMod.LOGGER.warn("TOK[{}] {}", ti, tk.toString());
                    }
                }
            } catch (Throwable dbgEx) {
                PjbClientMod.LOGGER.warn("Failed to lex for debug: {}", dbgEx.getMessage());
            }
            try {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc != null && mc.player != null && mc.inGameHud != null) {
                    mc.inGameHud.getChatHud().addMessage(Text.of("Failed to register script: " + msg));
                }
            } catch (Throwable ignore) {}
            return Map.of("status", "fail", "message", msg, "code", "SCRIPT_INSTALL_FAILED");
        } catch (Throwable t) {
            String msg = t.getMessage() == null ? t.toString() : t.getMessage();
            PjbClientMod.LOGGER.error("Internal error while registering script: {}", msg, t);
            try {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc != null && mc.player != null && mc.inGameHud != null) {
                    mc.inGameHud.getChatHud().addMessage(Text.of("Script internal error: " + msg));
                }
            } catch (Throwable ignore) {}
            return Map.of("status", "fail", "message", msg, "code", "SCRIPT_INTERNAL_ERROR");
        }
    }

    public static void executeEvent(ClientRuntime runtime, ClientRuntime.RegisteredScript script, String eventName, Object payload, String channel) {
        Object astObj = script.runtimeState().get("ast");
        if (!(astObj instanceof Program program)) return;
        Interpreter interp = new Interpreter(runtime, script);
        interp.execEvent(program, eventName, payload, channel);
    }

    /**
     * Helper: parse source without executing or touching runtime state.
     * Returns a map with status/ok or status/fail and message.
     */
    public static Map<String, Object> parseOnly(String source) {
        try {
            Lexer lexer = new Lexer(source == null ? "" : source);
            List<Token> tokens = lexer.lex();
            Parser parser = new Parser(tokens);
            parser.parseProgram();
            List<String> tokStr = new ArrayList<>();
            for (int i = 0; i < tokens.size(); i++) tokStr.add(i + ": " + tokens.get(i).toString());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("status", "ok");
            m.put("tokens", tokStr);
            return m;
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            e.printStackTrace(System.out);
            // attempt to lex as well to include tokens for debug
            try {
                Lexer lx = new Lexer(source == null ? "" : source);
                List<Token> toks = lx.lex();
                List<String> tokStr = new ArrayList<>();
                for (int i = 0; i < toks.size(); i++) tokStr.add(i + ": " + toks.get(i).toString());
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("status", "fail");
                m.put("message", msg);
                m.put("tokens", tokStr);
                return m;
            } catch (Exception ex) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("status", "fail");
                m.put("message", msg + "; additionally lex failed: " + ex.getMessage());
                return m;
            }
        }
    }

    /**************************************************************************
     * Lexer
     *************************************************************************/
    private enum TokenType {
        // structural
        INDENT, DEDENT, NEWLINE, EOF,
        // literals
        IDENTIFIER, NUMBER, STRING, FSTRING, BOOLEAN, NULL,
        // punctuation
        COLON, COMMA, LPAREN, RPAREN, LBRACE, RBRACE, LBRACKET, RBRACKET,
        DOT, AT, ARROW, ARROW_RIGHT,
        // operators
        PLUS, MINUS, STAR, SLASH, PERCENT, EQ, EQEQ, NEQ, LT, GT, LE, GE,
        AND, OR, NOT,
        // keywords
        DEF, STRUCT, IF, ELSE, WHILE, FOR, IN, TRY, EXCEPT, RETURN, THROW, IMPORT
    }

    private static final class Token {
        final TokenType type;
        final String lexeme;
        final Object literal;
        final int line;

        Token(TokenType type, String lexeme, Object literal, int line) {
            this.type = type;
            this.lexeme = lexeme;
            this.literal = literal;
            this.line = line;
        }

        @Override
        public String toString() {
            return type + "(" + lexeme + ")" + (literal == null ? "" : ":" + literal);
        }
    }

    private static final class Lexer {
        private final String src;
        private final List<Token> tokens = new ArrayList<>();
        // Track bracket/paren/brace depth across lines so we can support
        // implicit line continuation inside (), [] and {} (like Python).
        private int bracketDepth = 0;

        private static final Set<String> KEYWORDS = Set.of(
            "def", "struct", "if", "else", "while", "for", "in", "try", "except",
            "return", "throw", "import", "true", "false", "null", "and", "or", "not"
        );

        Lexer(String src) { this.src = src == null ? "" : src.replace("\r\n", "\n"); }

        List<Token> lex() throws ScriptException {
            List<String> lines = Arrays.asList(src.split("\n", -1));
            Deque<Integer> indentStack = new ArrayDeque<>();
            indentStack.push(0);

            int lineNo = 1;
            for (int i = 0; i < lines.size(); i++) {
                String raw = lines.get(i);
                // Skip BOM on first line
                if (i == 0 && raw.startsWith("\uFEFF")) raw = raw.substring(1);

                // Strip trailing CR
                if (raw.endsWith("\r")) raw = raw.substring(0, raw.length() - 1);

                // Count indentation (spaces only). Tabs treated as 4 spaces.
                int indent = 0;
                int pos = 0;
                while (pos < raw.length()) {
                    char c = raw.charAt(pos);
                    if (c == ' ') { indent++; pos++; }
                    else if (c == '\t') { indent += 4; pos++; }
                    else break;
                }

                String trimmed = raw.substring(pos);
                // Skip empty or comment-only lines
                if (trimmed.isBlank() || trimmed.stripLeading().startsWith("#")) {
                    lineNo++;
                    continue;
                }

                // If we're inside a bracketed/parenthesized expression, treat
                // this line as a continuation: do not emit INDENT/DEDENT tokens
                // and do not treat the line boundary as a statement terminator.
                boolean continued = bracketDepth > 0;

                if (!continued) {
                    if (indent > indentStack.peek()) {
                        indentStack.push(indent);
                        tokens.add(new Token(TokenType.INDENT, "INDENT", null, lineNo));
                    } else {
                        while (indent < indentStack.peek()) {
                            indentStack.pop();
                            tokens.add(new Token(TokenType.DEDENT, "DEDENT", null, lineNo));
                        }
                        if (indent != indentStack.peek()) {
                            throw new ScriptException("Indentation error at line " + lineNo);
                        }
                    }
                }

                // tokenize the trimmed line (this updates bracketDepth)
                scanLine(trimmed, lineNo);

                // Only emit a NEWLINE if not inside a bracketed expression
                if (bracketDepth == 0) tokens.add(new Token(TokenType.NEWLINE, "\n", null, lineNo));
                lineNo++;
            }

            // dedent remaining
            while (indentStack.size() > 1) {
                indentStack.pop();
                tokens.add(new Token(TokenType.DEDENT, "DEDENT", null, Math.max(1, src.length())));
            }

            tokens.add(new Token(TokenType.EOF, "EOF", null, lineNo));
            return tokens;
        }

        private void scanLine(String s, int lineNo) throws ScriptException {
            int i = 0;
            int n = s.length();
            while (i < n) {
                char c = s.charAt(i);
                if (Character.isWhitespace(c)) { i++; continue; }
                // identifiers / keywords
                if (Character.isLetter(c) || c == '_') {
                    // special-case: f-string prefix directly before a quote should
                    // be treated as part of the string token, not an identifier.
                    if (c == 'f' && i + 1 < n && (s.charAt(i + 1) == '"' || s.charAt(i + 1) == '\'')) {
                        // fall through to string handling below by advancing to the quote
                    } else {
                        int j = i + 1;
                        while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '_')) j++;
                        String word = s.substring(i, j);
                        String lw = word;
                        switch (lw) {
                            case "true", "false" -> tokens.add(new Token(TokenType.BOOLEAN, word, Boolean.valueOf(word.equals("true")), lineNo));
                            case "null" -> tokens.add(new Token(TokenType.NULL, word, null, lineNo));
                            case "def" -> tokens.add(new Token(TokenType.DEF, word, null, lineNo));
                            case "struct" -> tokens.add(new Token(TokenType.STRUCT, word, null, lineNo));
                            case "if" -> tokens.add(new Token(TokenType.IF, word, null, lineNo));
                            case "else" -> tokens.add(new Token(TokenType.ELSE, word, null, lineNo));
                            case "while" -> tokens.add(new Token(TokenType.WHILE, word, null, lineNo));
                            case "for" -> tokens.add(new Token(TokenType.FOR, word, null, lineNo));
                            case "in" -> tokens.add(new Token(TokenType.IN, word, null, lineNo));
                            case "try" -> tokens.add(new Token(TokenType.TRY, word, null, lineNo));
                            case "except" -> tokens.add(new Token(TokenType.EXCEPT, word, null, lineNo));
                            case "return" -> tokens.add(new Token(TokenType.RETURN, word, null, lineNo));
                            case "throw" -> tokens.add(new Token(TokenType.THROW, word, null, lineNo));
                            case "import" -> tokens.add(new Token(TokenType.IMPORT, word, null, lineNo));
                            case "and" -> tokens.add(new Token(TokenType.AND, word, null, lineNo));
                            case "or" -> tokens.add(new Token(TokenType.OR, word, null, lineNo));
                            case "not" -> tokens.add(new Token(TokenType.NOT, word, null, lineNo));
                            default -> tokens.add(new Token(TokenType.IDENTIFIER, word, word, lineNo));
                        }
                        i = j;
                        continue;
                    }
                }

                // numbers (supports decimal, floats, and C-style prefixed ints: 0x, 0b, 0o)
                if (Character.isDigit(c)) {
                    // Handle C-style prefixed integers starting with 0x/0b/0o
                    if (c == '0' && i + 1 < n) {
                        char p = s.charAt(i + 1);
                        if (p == 'x' || p == 'X') {
                            int j = i + 2;
                            while (j < n) {
                                char ch = s.charAt(j);
                                if (ch == '_' || (ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'f') || (ch >= 'A' && ch <= 'F')) { j++; continue; }
                                break;
                            }
                            String lex = s.substring(i, j);
                            String hex = lex.length() > 2 ? lex.substring(2).replace("_", "") : "0";
                            try {
                                long val = Long.parseUnsignedLong(hex, 16);
                                tokens.add(new Token(TokenType.NUMBER, lex, Long.valueOf(val), lineNo));
                            } catch (Exception ex) {
                                tokens.add(new Token(TokenType.NUMBER, lex, Long.valueOf(0L), lineNo));
                            }
                            i = j;
                            continue;
                        } else if (p == 'b' || p == 'B') {
                            int j = i + 2;
                            while (j < n) {
                                char ch = s.charAt(j);
                                if (ch == '_' || ch == '0' || ch == '1') { j++; continue; }
                                break;
                            }
                            String lex = s.substring(i, j);
                            String bin = lex.length() > 2 ? lex.substring(2).replace("_", "") : "0";
                            try {
                                long val = Long.parseUnsignedLong(bin, 2);
                                tokens.add(new Token(TokenType.NUMBER, lex, Long.valueOf(val), lineNo));
                            } catch (Exception ex) {
                                tokens.add(new Token(TokenType.NUMBER, lex, Long.valueOf(0L), lineNo));
                            }
                            i = j;
                            continue;
                        } else if (p == 'o' || p == 'O') {
                            int j = i + 2;
                            while (j < n) {
                                char ch = s.charAt(j);
                                if (ch == '_' || (ch >= '0' && ch <= '7')) { j++; continue; }
                                break;
                            }
                            String lex = s.substring(i, j);
                            String oct = lex.length() > 2 ? lex.substring(2).replace("_", "") : "0";
                            try {
                                long val = Long.parseUnsignedLong(oct, 8);
                                tokens.add(new Token(TokenType.NUMBER, lex, Long.valueOf(val), lineNo));
                            } catch (Exception ex) {
                                tokens.add(new Token(TokenType.NUMBER, lex, Long.valueOf(0L), lineNo));
                            }
                            i = j;
                            continue;
                        }
                    }

                    // Decimal / float parsing, allow underscores as digit separators
                    int j = i + 1;
                    while (j < n && (Character.isDigit(s.charAt(j)) || s.charAt(j) == '_')) j++;
                    boolean hasDot = false;
                    if (j < n && s.charAt(j) == '.') {
                        hasDot = true;
                        j++;
                        while (j < n && (Character.isDigit(s.charAt(j)) || s.charAt(j) == '_')) j++;
                    }
                    String raw = s.substring(i, j);
                    String cleaned = raw.replace("_", "");
                    if (hasDot) {
                        try {
                            tokens.add(new Token(TokenType.NUMBER, raw, Double.parseDouble(cleaned), lineNo));
                        } catch (Exception ex) {
                            tokens.add(new Token(TokenType.NUMBER, raw, Double.valueOf(0.0), lineNo));
                        }
                    } else {
                        try {
                            long v = Long.parseLong(cleaned);
                            if (v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE) tokens.add(new Token(TokenType.NUMBER, raw, Integer.valueOf((int) v), lineNo));
                            else tokens.add(new Token(TokenType.NUMBER, raw, Long.valueOf(v), lineNo));
                        } catch (Exception ex) {
                            try {
                                double dv = Double.parseDouble(cleaned);
                                tokens.add(new Token(TokenType.NUMBER, raw, dv, lineNo));
                            } catch (Exception ex2) {
                                tokens.add(new Token(TokenType.NUMBER, raw, Integer.valueOf(0), lineNo));
                            }
                        }
                    }
                    i = j;
                    continue;
                }

                // strings (including f-strings: prefix 'f' immediately before quote)
                if (c == '"' || c == '\'' || (c == 'f' && i + 1 < n && (s.charAt(i + 1) == '"' || s.charAt(i + 1) == '\''))) {
                    boolean fstring = false;
                    char quote;
                    int start;
                    if (c == 'f') {
                        fstring = true;
                        quote = s.charAt(i + 1);
                        start = i; // include the leading 'f' in lexeme
                        int j = i + 2;
                        StringBuilder sb = new StringBuilder();
                        while (j < n) {
                            char ch = s.charAt(j);
                            if (ch == '\\') {
                                if (j + 1 < n) {
                                    sb.append(s.charAt(j + 1));
                                    j += 2;
                                    continue;
                                }
                            }
                            if (ch == quote) { j++; break; }
                            sb.append(ch);
                            j++;
                        }
                        String lit = sb.toString();
                        tokens.add(new Token(TokenType.FSTRING, s.substring(start, Math.min(n, start + (j - start))), lit, lineNo));
                        i = j;
                        continue;
                    } else {
                        quote = c;
                        int startPos = i;
                        int j = i + 1;
                        StringBuilder sb = new StringBuilder();
                        while (j < n) {
                            char ch = s.charAt(j);
                            if (ch == '\\') {
                                if (j + 1 < n) {
                                    sb.append(s.charAt(j + 1));
                                    j += 2;
                                    continue;
                                }
                            }
                            if (ch == quote) { j++; break; }
                            sb.append(ch);
                            j++;
                        }
                        String lit = sb.toString();
                        tokens.add(new Token(TokenType.STRING, s.substring(startPos, Math.min(n, j)), lit, lineNo));
                        i = j;
                        continue;
                    }
                }

                // operators and punctuation
                switch (c) {
                    case ':' -> { tokens.add(new Token(TokenType.COLON, ":", null, lineNo)); i++; }
                    case ',' -> { tokens.add(new Token(TokenType.COMMA, ",", null, lineNo)); i++; }
                    case '(' -> { tokens.add(new Token(TokenType.LPAREN, "(", null, lineNo)); bracketDepth++; i++; }
                    case ')' -> { tokens.add(new Token(TokenType.RPAREN, ")", null, lineNo)); bracketDepth--; if (bracketDepth < 0) throw new ScriptException("Unmatched ')' on line " + lineNo); i++; }
                    case '[' -> { tokens.add(new Token(TokenType.LBRACKET, "[", null, lineNo)); bracketDepth++; i++; }
                    case ']' -> { tokens.add(new Token(TokenType.RBRACKET, "]", null, lineNo)); bracketDepth--; if (bracketDepth < 0) throw new ScriptException("Unmatched ']' on line " + lineNo); i++; }
                    case '{' -> { tokens.add(new Token(TokenType.LBRACE, "{", null, lineNo)); bracketDepth++; i++; }
                    case '}' -> { tokens.add(new Token(TokenType.RBRACE, "}", null, lineNo)); bracketDepth--; if (bracketDepth < 0) throw new ScriptException("Unmatched '}' on line " + lineNo); i++; }
                    case '.' -> { tokens.add(new Token(TokenType.DOT, ".", null, lineNo)); i++; }
                    case '@' -> { tokens.add(new Token(TokenType.AT, "@", null, lineNo)); i++; }
                    case '+' -> { tokens.add(new Token(TokenType.PLUS, "+", null, lineNo)); i++; }
                    case '-' -> {
                        if (i + 1 < n && s.charAt(i + 1) == '>') { tokens.add(new Token(TokenType.ARROW, "->", null, lineNo)); i += 2; }
                        else { tokens.add(new Token(TokenType.MINUS, "-", null, lineNo)); i++; }
                    }
                    case '*' -> { tokens.add(new Token(TokenType.STAR, "*", null, lineNo)); i++; }
                    case '/' -> { tokens.add(new Token(TokenType.SLASH, "/", null, lineNo)); i++; }
                    case '%' -> { tokens.add(new Token(TokenType.PERCENT, "%", null, lineNo)); i++; }
                    case '=' -> {
                        if (i + 1 < n && s.charAt(i + 1) == '=') { tokens.add(new Token(TokenType.EQEQ, "==", null, lineNo)); i += 2; }
                        else { tokens.add(new Token(TokenType.EQ, "=", null, lineNo)); i++; }
                    }
                    case '!' -> {
                        if (i + 1 < n && s.charAt(i + 1) == '=') { tokens.add(new Token(TokenType.NEQ, "!=", null, lineNo)); i += 2; }
                        else throw new ScriptException("Unexpected character '!' at " + lineNo);
                    }
                    case '<' -> {
                        if (i + 1 < n && s.charAt(i + 1) == '=') { tokens.add(new Token(TokenType.LE, "<=", null, lineNo)); i += 2; }
                        else { tokens.add(new Token(TokenType.LT, "<", null, lineNo)); i++; }
                    }
                    case '>' -> {
                        if (i + 1 < n && s.charAt(i + 1) == '=') { tokens.add(new Token(TokenType.GE, ">=", null, lineNo)); i += 2; }
                        else { tokens.add(new Token(TokenType.GT, ">", null, lineNo)); i++; }
                    }
                    default -> throw new ScriptException("Unexpected character '" + c + "' on line " + lineNo);
                }
            }
        }
    }

    /**************************************************************************
     * Parser -> AST
     *************************************************************************/
    private static final class ScriptException extends Exception {
        ScriptException(String msg) { super(msg); }
    }

    private static final class Parser {
        private final List<Token> tokens;
        private int pos = 0;

        Parser(List<Token> tokens) { this.tokens = tokens; }

        Program parseProgram() throws ScriptException {
            List<Stmt> stmts = new ArrayList<>();
            while (!isAtEnd()) {
                if (check(TokenType.NEWLINE)) { advance(); continue; }
                Stmt s = parseStatement();
                stmts.add(s);
            }
            return new Program(stmts);
        }

        private Stmt parseStatement() throws ScriptException {
            if (match(TokenType.DEF)) return parseFuncDef(new ArrayList<>());
            if (match(TokenType.AT)) return parseDecoratedStmt();
            if (match(TokenType.STRUCT)) return parseStructDef();
            if (match(TokenType.IF)) return parseIf();
            if (match(TokenType.WHILE)) return parseWhile();
            if (match(TokenType.FOR)) return parseFor();
            if (match(TokenType.TRY)) return parseTry();
            if (match(TokenType.RETURN)) return parseReturn();
            if (match(TokenType.THROW)) return parseThrow();
            if (match(TokenType.IMPORT)) return parseImport();

            // simple statements or assignment
            Stmt s = parseSimpleStmt();
            return s;
        }

        private Stmt parseImport() throws ScriptException {
            // Support both `import("path")` and `import "path"` styles.
            String alias = null;
            Token path;
            if (match(TokenType.LPAREN)) {
                path = consume(TokenType.STRING, "Expected string path in import()");
                consume(TokenType.RPAREN, "Expected ')' after import");
            } else {
                path = consume(TokenType.STRING, "Expected string path in import()");
            }

            if (check(TokenType.IDENTIFIER) && "as".equalsIgnoreCase(peek().lexeme)) {
                // consume 'as' identifier
                advance();
                Token aliasTok = consume(TokenType.IDENTIFIER, "Expected alias identifier after as");
                alias = aliasTok.lexeme;
            }
            consume(TokenType.NEWLINE, "Expected newline after import");
            return new ImportStmt(String.valueOf(path.literal), alias);
        }

        private Stmt parseReturn() throws ScriptException {
            Expr value = null;
            if (!check(TokenType.NEWLINE)) value = parseExpr();
            if (check(TokenType.NEWLINE)) advance();
            return new ReturnStmt(value);
        }

        private Stmt parseThrow() throws ScriptException {
            consume(TokenType.LPAREN, "Expected '(' after throw");
            Expr e = parseExpr();
            consume(TokenType.RPAREN, "Expected ')' after throw");
            consume(TokenType.NEWLINE, "Expected newline after throw");
            return new ThrowStmt(e);
        }

        private Stmt parseTry() throws ScriptException {
            consume(TokenType.COLON, "Expected ':' after try");
            consume(TokenType.NEWLINE, "Expected newline after try:");
            consume(TokenType.INDENT, "Expected indented block for try");
            List<Stmt> tryBlock = new ArrayList<>();
            while (!match(TokenType.DEDENT)) {
                tryBlock.add(parseStatement());
            }
            // expect except
            consume(TokenType.EXCEPT, "Expected 'except' after try block");
            Token exVar = consume(TokenType.IDENTIFIER, "Expected exception identifier after except");
            consume(TokenType.COLON, "Expected ':' after except");
            consume(TokenType.NEWLINE, "Expected newline after except:");
            consume(TokenType.INDENT, "Expected indented block for except");
            List<Stmt> exceptBlock = new ArrayList<>();
            while (!match(TokenType.DEDENT)) {
                exceptBlock.add(parseStatement());
            }
            return new TryStmt(tryBlock, String.valueOf(exVar.literal), exceptBlock);
        }

        private Stmt parseFor() throws ScriptException {
            Token var = consume(TokenType.IDENTIFIER, "Expected identifier in for");
            consume(TokenType.IN, "Expected 'in' in for");
            Expr iterable = parseExpr();
            consume(TokenType.COLON, "Expected ':' after for");
            consume(TokenType.NEWLINE, "Expected newline after for:");
            consume(TokenType.INDENT, "Expected indented block for for");
            List<Stmt> body = new ArrayList<>();
            while (!match(TokenType.DEDENT)) body.add(parseStatement());
            return new ForStmt(String.valueOf(var.literal), iterable, body);
        }

        private Stmt parseWhile() throws ScriptException {
            Expr cond = parseExpr();
            consume(TokenType.COLON, "Expected ':' after while condition");
            consume(TokenType.NEWLINE, "Expected newline after while:");
            consume(TokenType.INDENT, "Expected indented block for while");
            List<Stmt> body = new ArrayList<>();
            while (!match(TokenType.DEDENT)) body.add(parseStatement());
            return new WhileStmt(cond, body);
        }

        private Stmt parseIf() throws ScriptException {
            Expr cond = parseExpr();
            consume(TokenType.COLON, "Expected ':' after if condition");
            consume(TokenType.NEWLINE, "Expected newline after if:");
            consume(TokenType.INDENT, "Expected indented block for if");
            List<Stmt> thenBlock = new ArrayList<>();
            while (!match(TokenType.DEDENT)) thenBlock.add(parseStatement());
            List<Stmt> elseBlock = null;
            if (match(TokenType.ELSE)) {
                consume(TokenType.COLON, "Expected ':' after else");
                consume(TokenType.NEWLINE, "Expected newline after else:");
                consume(TokenType.INDENT, "Expected indented block for else");
                elseBlock = new ArrayList<>();
                while (!match(TokenType.DEDENT)) elseBlock.add(parseStatement());
            }
            return new IfStmt(cond, thenBlock, elseBlock);
        }

        private Stmt parseStructDef() throws ScriptException {
            Token name = consume(TokenType.IDENTIFIER, "Expected identifier for struct");
            consume(TokenType.COLON, "Expected ':' after struct name");
            consume(TokenType.NEWLINE, "Expected newline after struct:");
            consume(TokenType.INDENT, "Expected indented block for struct");
            List<StructField> fields = new ArrayList<>();
            while (!match(TokenType.DEDENT)) {
                Token f = consume(TokenType.IDENTIFIER, "Expected field name");
                Expr expr = null;
                if (match(TokenType.EQ)) expr = parseExpr();
                consume(TokenType.NEWLINE, "Expected newline after struct field");
                fields.add(new StructField(String.valueOf(f.literal), expr));
            }
            return new StructDefStmt(String.valueOf(name.literal), fields);
        }

        private Stmt parseDecoratedStmt() throws ScriptException {
            // we've consumed the first '@'
            List<DecoratorNode> decorators = new ArrayList<>();
            while (true) {
                Token first = consume(TokenType.IDENTIFIER, "Expected decorator name after @");
                // support dotted decorator names like `m.add_button`
                Expr decoratorExpr = new VarExpr(first.lexeme);
                while (match(TokenType.DOT)) {
                    Token part = consume(TokenType.IDENTIFIER, "Expected identifier after '.' in decorator name");
                    decoratorExpr = new AttrExpr(decoratorExpr, part.lexeme);
                }
                consume(TokenType.LPAREN, "Expected '(' after decorator");
                List<Expr> args = new ArrayList<>();
                if (!check(TokenType.RPAREN)) {
                    args.add(parseExpr());
                    while (match(TokenType.COMMA)) args.add(parseExpr());
                }
                consume(TokenType.RPAREN, "Expected ')' after decorator args");

                // If this '@event(...)' is followed by ':' then it's an event block (target of the decorators)
                if ("event".equals(first.lexeme)) {
                    // Normal form: @event(...) : <block>
                    if (check(TokenType.COLON)) {
                        consume(TokenType.COLON, "Expected ':' after event decorator");
                        consume(TokenType.NEWLINE, "Expected newline after event decorator");
                        consume(TokenType.INDENT, "Expected indented block for event");
                        List<Stmt> body = new ArrayList<>();
                        while (!match(TokenType.DEDENT)) body.add(parseStatement());
                            String ev = null;
                            List<String> eventArgs = new ArrayList<>();
                            if (!args.isEmpty() && args.get(0) instanceof LiteralExpr le && le.value instanceof String) ev = (String) le.value;
                            // collect remaining literal string args as event args (e.g., channel)
                            for (int ai = 1; ai < args.size(); ai++) {
                                Expr ae = args.get(ai);
                                if (ae instanceof LiteralExpr le2 && le2.value instanceof String) eventArgs.add((String) le2.value);
                            }
                            return new EventStmt(ev == null ? "" : ev, body, decorators, List.of(), eventArgs);
                    }

                    // Arrow form: @event(...) -> arg1, arg2: <block>
                    if (check(TokenType.ARROW)) {
                        // consume the '->'
                        advance();
                        List<String> cbParams = new ArrayList<>();
                        // at least one identifier expected
                        Token firstParam = consume(TokenType.IDENTIFIER, "Expected identifier after '->' in decorator");
                        cbParams.add(firstParam.lexeme);
                        while (match(TokenType.COMMA)) {
                            Token p = consume(TokenType.IDENTIFIER, "Expected identifier after ',' in decorator callback args");
                            cbParams.add(p.lexeme);
                        }
                        consume(TokenType.COLON, "Expected ':' after decorator callback args");
                        consume(TokenType.NEWLINE, "Expected newline after event decorator");
                        consume(TokenType.INDENT, "Expected indented block for event");
                        List<Stmt> body = new ArrayList<>();
                        while (!match(TokenType.DEDENT)) body.add(parseStatement());
                        String ev = null;
                        List<String> eventArgs = new ArrayList<>();
                        if (!args.isEmpty() && args.get(0) instanceof LiteralExpr le && le.value instanceof String) ev = (String) le.value;
                        for (int ai = 1; ai < args.size(); ai++) {
                            Expr ae = args.get(ai);
                            if (ae instanceof LiteralExpr le2 && le2.value instanceof String) eventArgs.add((String) le2.value);
                        }
                        return new EventStmt(ev == null ? "" : ev, body, decorators, cbParams, eventArgs);
                    }
                }

                consume(TokenType.NEWLINE, "Expected newline after decorator");
                decorators.add(new DecoratorNode(decoratorExpr, args));

                if (check(TokenType.AT)) {
                    // another decorator line
                    match(TokenType.AT);
                    continue;
                }

                if (match(TokenType.DEF)) return parseFuncDef(decorators);
                throw new ScriptException("Expected function definition after decorator(s)");
            }
        }

        private Stmt parseFuncDef(List<DecoratorNode> decorators) throws ScriptException {
            Token name = consume(TokenType.IDENTIFIER, "Expected function name");
            consume(TokenType.LPAREN, "Expected '(' after function name");
            List<Param> params = new ArrayList<>();
            if (!check(TokenType.RPAREN)) {
                do {
                    Token p = consume(TokenType.IDENTIFIER, "Expected parameter name");
                    Expr defaultVal = null;
                    if (match(TokenType.EQ)) defaultVal = parseExpr();
                    params.add(new Param(String.valueOf(p.literal), defaultVal));
                } while (match(TokenType.COMMA));
            }
            consume(TokenType.RPAREN, "Expected ')' after parameters");
            // optional return type arrow
            if (match(TokenType.ARROW)) {
                // skip type identifier
                if (check(TokenType.IDENTIFIER)) advance();
            }
            consume(TokenType.COLON, "Expected ':' after function header");
            consume(TokenType.NEWLINE, "Expected newline after function header");
            consume(TokenType.INDENT, "Expected indented block for function");
            List<Stmt> body = new ArrayList<>();
            while (!match(TokenType.DEDENT)) body.add(parseStatement());
            return new FuncDefStmt(String.valueOf(name.literal), params, body, decorators == null ? List.of() : decorators);
        }

        private Stmt parseSimpleStmt() throws ScriptException {
            // Lookahead to decide whether this is an assignment target (identifier or dotted attribute)
            int la = pos;
            boolean potentialTarget = false;
            if (la < tokens.size() && tokens.get(la).type == TokenType.IDENTIFIER) {
                la++;
                while (la + 1 < tokens.size() && tokens.get(la).type == TokenType.DOT && tokens.get(la + 1).type == TokenType.IDENTIFIER) {
                    la += 2;
                }
                if (la < tokens.size()) {
                    TokenType next = tokens.get(la).type;
                    if (next == TokenType.EQ) potentialTarget = true;
                    else if (next == TokenType.PLUS && la + 1 < tokens.size() && tokens.get(la + 1).type == TokenType.EQ) potentialTarget = true;
                    else if (next == TokenType.MINUS && la + 1 < tokens.size() && tokens.get(la + 1).type == TokenType.EQ) potentialTarget = true;
                    else if (next == TokenType.STAR && la + 1 < tokens.size() && tokens.get(la + 1).type == TokenType.EQ) potentialTarget = true;
                    else if (next == TokenType.SLASH && la + 1 < tokens.size() && tokens.get(la + 1).type == TokenType.EQ) potentialTarget = true;
                    else if (next == TokenType.PERCENT && la + 1 < tokens.size() && tokens.get(la + 1).type == TokenType.EQ) potentialTarget = true;
                }
            }

            if (potentialTarget) {
                // consume target (identifier and dotted attributes)
                Expr left = null;
                Token first = consume(TokenType.IDENTIFIER, "Expected identifier in assignment target");
                left = new VarExpr(first.lexeme);
                while (match(TokenType.DOT)) {
                    Token name = consume(TokenType.IDENTIFIER, "Expected attribute name after '.'");
                    left = new AttrExpr(left, name.lexeme);
                }

                // compound assignments
                if (match(TokenType.PLUS) && match(TokenType.EQ)) {
                    Expr rhs = parseExpr();
                    consume(TokenType.NEWLINE, "Expected newline after assignment");
                    if (left instanceof VarExpr ve) return new AssignStmt(ve.name, new BinaryExpr(new VarExpr(ve.name), "+", rhs));
                    throw new ScriptException("Invalid assignment target on line " + peek().line);
                }
                if (match(TokenType.MINUS) && match(TokenType.EQ)) {
                    Expr rhs = parseExpr();
                    consume(TokenType.NEWLINE, "Expected newline after assignment");
                    if (left instanceof VarExpr ve) return new AssignStmt(ve.name, new BinaryExpr(new VarExpr(ve.name), "-", rhs));
                    throw new ScriptException("Invalid assignment target on line " + peek().line);
                }
                if (match(TokenType.STAR) && match(TokenType.EQ)) {
                    Expr rhs = parseExpr();
                    consume(TokenType.NEWLINE, "Expected newline after assignment");
                    if (left instanceof VarExpr ve) return new AssignStmt(ve.name, new BinaryExpr(new VarExpr(ve.name), "*", rhs));
                    throw new ScriptException("Invalid assignment target on line " + peek().line);
                }
                if (match(TokenType.SLASH) && match(TokenType.EQ)) {
                    Expr rhs = parseExpr();
                    consume(TokenType.NEWLINE, "Expected newline after assignment");
                    if (left instanceof VarExpr ve) return new AssignStmt(ve.name, new BinaryExpr(new VarExpr(ve.name), "/", rhs));
                    throw new ScriptException("Invalid assignment target on line " + peek().line);
                }
                if (match(TokenType.PERCENT) && match(TokenType.EQ)) {
                    Expr rhs = parseExpr();
                    consume(TokenType.NEWLINE, "Expected newline after assignment");
                    if (left instanceof VarExpr ve) return new AssignStmt(ve.name, new BinaryExpr(new VarExpr(ve.name), "%", rhs));
                    throw new ScriptException("Invalid assignment target on line " + peek().line);
                }

                // simple assignment
                if (match(TokenType.EQ)) {
                    Expr rhs = parseExpr();
                    consume(TokenType.NEWLINE, "Expected newline after assignment");
                    if (left instanceof VarExpr ve) return new AssignStmt(ve.name, rhs);
                    throw new ScriptException("Invalid assignment target on line " + peek().line);
                }

                // If target-like pattern not followed by assignment operator, fall back to expression statement
                // (e.g., function call like a.b()) -> reset position and parse full expression
                // reset pos back to start of the potential target
                int back = pos - 1;
                while (back >= 0 && tokens.get(back).type != TokenType.NEWLINE) back--;
                pos = back + 1;
                Expr full = parseExpr();
                consume(TokenType.NEWLINE, "Expected newline after statement");
                return new ExprStmt(full);
            }

            // Not an assignment target: parse as full expression
            Expr full = parseExpr();
            consume(TokenType.NEWLINE, "Expected newline after statement");
            return new ExprStmt(full);
        }

        private Expr parseExpr() throws ScriptException {
            return parseOr();
        }

        private Expr parseOr() throws ScriptException { Expr e = parseAnd(); while (match(TokenType.OR)) e = new BinaryExpr(e, "or", parseAnd()); return e; }
        private Expr parseAnd() throws ScriptException { Expr e = parseEquality(); while (match(TokenType.AND)) e = new BinaryExpr(e, "and", parseEquality()); return e; }
        private Expr parseEquality() throws ScriptException { Expr e = parseComparison(); while (match(TokenType.EQEQ) || match(TokenType.NEQ)) { Token op = previous(); e = new BinaryExpr(e, op.lexeme, parseComparison()); } return e; }
        private Expr parseComparison() throws ScriptException { Expr e = parseTerm(); while (match(TokenType.LT) || match(TokenType.GT) || match(TokenType.LE) || match(TokenType.GE)) { Token op = previous(); e = new BinaryExpr(e, op.lexeme, parseTerm()); } return e; }
        private Expr parseTerm() throws ScriptException { Expr e = parseFactor(); while (match(TokenType.PLUS) || match(TokenType.MINUS)) { Token op = previous(); e = new BinaryExpr(e, op.lexeme, parseFactor()); } return e; }
        private Expr parseFactor() throws ScriptException { Expr e = parseUnary(); while (match(TokenType.STAR) || match(TokenType.SLASH) || match(TokenType.PERCENT)) { Token op = previous(); e = new BinaryExpr(e, op.lexeme, parseUnary()); } return e; }
        private Expr parseUnary() throws ScriptException { if (match(TokenType.NOT) || match(TokenType.MINUS)) { Token op = previous(); return new UnaryExpr(op.lexeme, parseUnary()); } return parseCall(); }

        private Expr parseCall() throws ScriptException {
            Expr expr = parsePrimary();
            while (true) {
                if (match(TokenType.LPAREN)) {
                    List<Arg> args = new ArrayList<>();
                    if (!check(TokenType.RPAREN)) {
                        do {
                            if (check(TokenType.IDENTIFIER) && lookaheadIsEq()) {
                                Token name = consume(TokenType.IDENTIFIER, "Expected kwarg name");
                                consume(TokenType.EQ, "Expected '=' after kwarg name");
                                Expr v = parseExpr();
                                args.add(new Arg(name.lexeme, v));
                            } else {
                                args.add(new Arg(null, parseExpr()));
                            }
                        } while (match(TokenType.COMMA));
                    }
                    consume(TokenType.RPAREN, "Expected ')' after call");
                    expr = new CallExpr(expr, args);
                    continue;
                }
                if (match(TokenType.DOT)) {
                    Token name = consume(TokenType.IDENTIFIER, "Expected attribute name after '.'");
                    expr = new AttrExpr(expr, name.lexeme);
                    continue;
                }
                break;
            }
            return expr;
        }

        private boolean lookaheadIsEq() { if (pos + 1 < tokens.size()) return tokens.get(pos + 1).type == TokenType.EQ; return false; }

        private Expr parsePrimary() throws ScriptException {
            // primary expressions
            if (match(TokenType.NUMBER)) return new LiteralExpr(previous().literal);
            if (match(TokenType.STRING)) return new LiteralExpr(previous().literal);
            if (match(TokenType.FSTRING)) return new FStringExpr(String.valueOf(previous().literal));
            if (match(TokenType.BOOLEAN)) return new LiteralExpr(previous().literal);
            if (match(TokenType.NULL)) return new LiteralExpr(null);
            if (match(TokenType.LBRACKET)) {
                List<Expr> items = new ArrayList<>();
                if (!match(TokenType.RBRACKET)) {
                    do { items.add(parseExpr()); } while (match(TokenType.COMMA));
                    consume(TokenType.RBRACKET, "Expected ']' after list");
                }
                return new ListExpr(items);
            }
            if (match(TokenType.LBRACE)) {
                Map<String, Expr> map = new LinkedHashMap<>();
                if (!match(TokenType.RBRACE)) {
                    do {
                        String keyName;
                        if (check(TokenType.IDENTIFIER)) {
                            Token keyTok = consume(TokenType.IDENTIFIER, "Expected identifier as key in dict");
                            keyName = keyTok.lexeme;
                        } else if (match(TokenType.STRING) || match(TokenType.FSTRING)) {
                            Token keyTok = previous();
                            keyName = String.valueOf(keyTok.literal);
                        } else {
                            throw new ScriptException("Expected identifier or string as key in dict (line " + peek().line + ")");
                        }

                        consume(TokenType.COLON, "Expected ':' in dict");
                        Expr val = parseExpr();
                        map.put(keyName, val);
                    } while (match(TokenType.COMMA));
                    consume(TokenType.RBRACE, "Expected '}' after dict");
                }
                return new DictExpr(map);
            }
            if (match(TokenType.IDENTIFIER)) return new VarExpr(previous().lexeme);

            throw new ScriptException("Unexpected token " + peek() + " (line " + peek().line + ")");
        }

        private boolean match(TokenType type) { if (check(type)) { advance(); return true; } return false; }
        private boolean check(TokenType type) { return !isAtEnd() && peek().type == type; }
        private Token advance() { if (!isAtEnd()) pos++; return previous(); }
        private boolean isAtEnd() { return peek().type == TokenType.EOF; }
        private Token peek() { return tokens.get(pos); }
        private Token previous() { return tokens.get(pos - 1); }
        private Token consume(TokenType type, String msg) throws ScriptException { if (check(type)) return advance(); throw new ScriptException(msg + " (line " + peek().line + ")"); }
    }

    /**************************************************************************
     * AST nodes
     *************************************************************************/
    private interface Stmt {}
    private interface Expr {}

    private static final class Program {
        final List<Stmt> body;
        Program(List<Stmt> body) { this.body = body; }
    }

    private static final class ImportStmt implements Stmt {
        final String path;
        final String alias;
        ImportStmt(String path, String alias) { this.path = path; this.alias = alias; }
    }

    private static final class StructField { final String name; final Expr defaultValue; StructField(String n, Expr dv) { this.name = n; this.defaultValue = dv; } }

    private static final class StructDefStmt implements Stmt { final String name; final List<StructField> fields; StructDefStmt(String name, List<StructField> fields) { this.name = name; this.fields = fields; } }

    private static final class DecoratorNode {
        final Expr target;
        final List<Expr> args;
        DecoratorNode(Expr target, List<Expr> args) { this.target = target; this.args = args == null ? List.of() : args; }
    }

    private static final class FuncDefStmt implements Stmt {
        final String name; final List<Param> params; final List<Stmt> body; final List<DecoratorNode> decorators;
        FuncDefStmt(String name, List<Param> params, List<Stmt> body, List<DecoratorNode> decorators) { this.name = name; this.params = params; this.body = body; this.decorators = decorators == null ? List.of() : decorators; }
    }

    private static final class EventStmt implements Stmt { final String eventName; final List<Stmt> body; final List<DecoratorNode> decorators; final List<String> params; final List<String> eventArgs; EventStmt(String eventName, List<Stmt> body, List<DecoratorNode> decorators, List<String> params, List<String> eventArgs) { this.eventName = eventName; this.body = body; this.decorators = decorators == null ? List.of() : decorators; this.params = params == null ? List.of() : params; this.eventArgs = eventArgs == null ? List.of() : eventArgs; } }

    private static final class IfStmt implements Stmt { final Expr cond; final List<Stmt> thenBlock; final List<Stmt> elseBlock; IfStmt(Expr c, List<Stmt> t, List<Stmt> e) { this.cond = c; this.thenBlock = t; this.elseBlock = e; } }
    private static final class WhileStmt implements Stmt { final Expr cond; final List<Stmt> body; WhileStmt(Expr c, List<Stmt> b) { this.cond = c; this.body = b; } }
    private static final class ForStmt implements Stmt { final String var; final Expr iterable; final List<Stmt> body; ForStmt(String v, Expr it, List<Stmt> b) { this.var = v; this.iterable = it; this.body = b; } }
    private static final class TryStmt implements Stmt { final List<Stmt> tryBlock; final String exVar; final List<Stmt> exceptBlock; TryStmt(List<Stmt> t, String exVar, List<Stmt> e) { this.tryBlock = t; this.exVar = exVar; this.exceptBlock = e; } }
    private static final class ReturnStmt implements Stmt { final Expr value; ReturnStmt(Expr v) { this.value = v; } }
    private static final class ThrowStmt implements Stmt { final Expr value; ThrowStmt(Expr v) { this.value = v; } }
    private static final class ExprStmt implements Stmt { final Expr expr; ExprStmt(Expr e) { this.expr = e; } }
    private static final class AssignStmt implements Stmt { final String target; final Expr value; AssignStmt(String t, Expr v) { this.target = t; this.value = v; } }

    private static final class Param { final String name; final Expr defaultValue; Param(String n, Expr d) { this.name = n; this.defaultValue = d; } }
    private static final class Arg { final String name; final Expr expr; Arg(String name, Expr expr) { this.name = name; this.expr = expr; } }

    private static final class VarExpr implements Expr { final String name; VarExpr(String name) { this.name = name; } }
    private static final class LiteralExpr implements Expr { final Object value; LiteralExpr(Object v) { this.value = v; } }
    private static final class FStringExpr implements Expr { final String value; FStringExpr(String v) { this.value = v; } }
    private static final class ListExpr implements Expr { final List<Expr> items; ListExpr(List<Expr> items) { this.items = items; } }
    private static final class DictExpr implements Expr { final Map<String, Expr> map; DictExpr(Map<String, Expr> m) { this.map = m; } }
    private static final class BinaryExpr implements Expr { final Expr left; final String op; final Expr right; BinaryExpr(Expr l, String op, Expr r) { this.left = l; this.op = op; this.right = r; } }
    private static final class UnaryExpr implements Expr { final String op; final Expr right; UnaryExpr(String op, Expr r) { this.op = op; this.right = r; } }
    private static final class CallExpr implements Expr { final Expr callee; final List<Arg> args; CallExpr(Expr c, List<Arg> args) { this.callee = c; this.args = args; } }
    private static final class AttrExpr implements Expr { final Expr object; final String name; AttrExpr(Expr obj, String name) { this.object = obj; this.name = name; } }

    /**************************************************************************
     * Interpreter
     *************************************************************************/
    private static final class ScriptRuntimeException extends RuntimeException { ScriptRuntimeException(String m) { super(m); } }

    private static final class ReturnControl extends RuntimeException { final Object value; ReturnControl(Object v) { this.value = v; } }

    private static final class ThrowControl extends RuntimeException { final Object value; ThrowControl(Object v) { this.value = v; } }

    private static final class FunctionValue {
        final String name;
        final List<Param> params;
        final List<Stmt> body;
        final Map<String, Object> closure;

        FunctionValue(String name, List<Param> params, List<Stmt> body, Map<String, Object> closure) {
            this.name = name; this.params = params; this.body = body; this.closure = new HashMap<>(closure);
        }
    }

    private static final class HandlerRecord {
        final Object handler;
        final List<String> eventArgs;
        HandlerRecord(Object handler, List<String> eventArgs) { this.handler = handler; this.eventArgs = eventArgs == null ? List.of() : eventArgs; }
    }

    private static final class Interpreter {
        private final ClientRuntime runtime;
        private final ClientRuntime.RegisteredScript script;
        private final Map<String, Object> globals;
        private final ClientPacketRouter router;

        Interpreter(ClientRuntime runtime, ClientRuntime.RegisteredScript script) {
            this.runtime = runtime; this.script = script;
            Object g = script.runtimeState().get("globals");
            if (g instanceof Map<?, ?>) this.globals = (Map<String,Object>) g; else this.globals = new ConcurrentHashMap<>();
            this.router = PjbClientMod.packetRouter();
            // inject builtins
            initBuiltins();
        }

        private void initBuiltins() {
            globals.putIfAbsent("print", (Function<Object[], Object>) args -> { StringBuilder sb = new StringBuilder(); for (int i=0;i<args.length;i++){ if (i>0) sb.append(' '); sb.append(String.valueOf(args[i])); } PjbClientMod.LOGGER.info(sb.toString()); return null; });
            globals.putIfAbsent("len", (Function<Object[], Object>) args -> { if (args.length==0) return 0; Object o = args[0]; if (o instanceof List<?> l) return l.size(); if (o instanceof Map<?,?> m) return m.size(); if (o instanceof String s) return s.length(); return 0; });
            globals.putIfAbsent("range", (Function<Object[], Object>) args -> {
                List<Integer> out = new ArrayList<>();
                if (args.length == 1 && args[0] instanceof Number n) {
                    int end = ((Number)n).intValue(); for (int i=0;i<end;i++) out.add(i);
                } else if (args.length == 2 && args[0] instanceof Number a && args[1] instanceof Number b) {
                    int A = ((Number)a).intValue(), B = ((Number)b).intValue(); for (int i=A;i<B;i++) out.add(i);
                }
                return out;
            });
            globals.putIfAbsent("int", (Function<Object[], Object>) args -> {
                if (args.length == 0) return 0;
                Object v = args[0];
                if (v instanceof Number n) return Integer.valueOf(((Number)n).intValue());
                try { double d = Double.parseDouble(String.valueOf(v)); return Integer.valueOf((int) d); } catch (Exception ex) { try { return Integer.valueOf(Integer.parseInt(String.valueOf(v))); } catch (Exception ex2) { return 0; } }
            });
            globals.putIfAbsent("float", (Function<Object[], Object>) args -> {
                if (args.length == 0) return 0.0;
                Object v = args[0];
                if (v instanceof Number n) return Double.valueOf(((Number)n).doubleValue());
                try { return Double.valueOf(Double.parseDouble(String.valueOf(v))); } catch (Exception ex) { return 0.0; }
            });
            globals.putIfAbsent("str", (Function<Object[], Object>) args -> {
                if (args.length == 0) return "";
                return String.valueOf(args[0]);
            });
            globals.putIfAbsent("bool", (Function<Object[], Object>) args -> {
                if (args.length == 0) return Boolean.FALSE;
                Object v = args[0];
                if (v == null) return Boolean.FALSE;
                if (v instanceof Boolean b) return b;
                if (v instanceof Number n) return n.doubleValue() != 0.0;
                if (v instanceof String s) return !s.isEmpty();
                if (v instanceof java.util.Collection<?> c) return !c.isEmpty();
                if (v instanceof java.util.Map<?,?> m) return !m.isEmpty();
                return Boolean.TRUE;
            });
            globals.putIfAbsent("round", (Function<Object[], Object>) args -> {
                if (args.length == 0) return 0;
                double val = args[0] instanceof Number n ? n.doubleValue() : Double.parseDouble(String.valueOf(args[0]));
                int ndigits = 0;
                if (args.length >= 2 && args[1] instanceof Number nn) ndigits = ((Number) nn).intValue();
                if (ndigits == 0) return Integer.valueOf((int) Math.round(val));
                double factor = Math.pow(10.0, ndigits);
                double r = Math.round(val * factor) / factor;
                return Double.valueOf(r);
            });
            globals.putIfAbsent("request", (Function<Object[], Object>) args -> {
                // request expects a single dict/map argument describing the request
                if (args.length == 1 && args[0] instanceof Map<?, ?> m) {
                    Map<String, Object> payload = new LinkedHashMap<>();
                    for (Map.Entry<?, ?> e : ((Map<?, ?>) m).entrySet()) payload.put(String.valueOf(e.getKey()), e.getValue());
                    return router.invokeCapability("request", payload);
                }
                return Map.of("status", "fail", "message", "request() expects a single map argument");
            });

            // send(channel, payload) -> sends custom network data to server via capability
            globals.putIfAbsent("send", (Function<Object[], Object>) args -> {
                if (args.length >= 1) {
                    String channel = args[0] == null ? "" : String.valueOf(args[0]);

                    Map<String, Object> payload;
                    if (args.length >= 2 && args[1] instanceof Map<?, ?> m2) {
                        Map<String, Object> tmp = new LinkedHashMap<>();
                        for (Map.Entry<?, ?> e : ((Map<?, ?>) m2).entrySet()) tmp.put(String.valueOf(e.getKey()), e.getValue());
                        payload = tmp;
                    } else if (args.length >= 2) {
                        payload = Map.of("value", args[1]);
                    } else {
                        payload = Map.of();
                    }

                    Map<String, Object> body = new LinkedHashMap<>();
                    body.put("channel", channel);
                    body.put("payload", payload == null ? Map.of() : payload);

                    @SuppressWarnings("unchecked")
                    Map<String, Object> res = (Map<String, Object>) router.invokeCapability("network.custom.send", body);
                    return res == null ? Map.of("status", "fail", "message", "send failed") : res;
                }
                return Map.of("status", "fail", "message", "send(channel, payload) expects at least a channel");
            });
            globals.putIfAbsent("capability", (Function<Object[], Object>) args -> {
                List<String> caps = new ArrayList<>();
                if (args.length == 1 && args[0] instanceof List<?> l) {
                    for (Object o : l) caps.add(String.valueOf(o));
                } else if (args.length > 0) {
                    for (Object o : args) caps.add(String.valueOf(o));
                } else {
                    return Map.of("status", "fail", "message", "capability() expects a list of strings");
                }
                script.runtimeState().put("declared_capabilities", caps);
                return null;
            });

            // logger(name) -> { info: fn, warn: fn, error: fn }
            globals.putIfAbsent("logger", (Function<Object[], Object>) args -> {
                String name = "script";
                if (args.length > 0 && args[0] != null) name = String.valueOf(args[0]);
                Map<String, Object> inner = new LinkedHashMap<>();
                final String loggerName = name;

                inner.put("info", (Function<Object[], Object>) (callArgs) -> {
                    String msg = "";
                    if (callArgs != null && callArgs.length > 0) {
                        Object last = callArgs[callArgs.length - 1];
                        if (last instanceof Map<?, ?> kw) {
                            Object m = kw.get("text");
                            if (m == null) m = kw.get("message");
                            if (m != null) msg = String.valueOf(m);
                            else if (callArgs.length > 0) msg = String.valueOf(callArgs[0]);
                        } else {
                            msg = String.valueOf(callArgs[0]);
                        }
                    }
                    PjbClientMod.LOGGER.info("[{}] {}", loggerName, msg);
                    return Map.of("status", "ok");
                });

                inner.put("warn", (Function<Object[], Object>) (callArgs) -> {
                    String msg = "";
                    if (callArgs != null && callArgs.length > 0) msg = String.valueOf(callArgs[0]);
                    PjbClientMod.LOGGER.warn("[{}] {}", loggerName, msg);
                    return Map.of("status", "ok");
                });

                inner.put("error", (Function<Object[], Object>) (callArgs) -> {
                    String msg = "";
                    if (callArgs != null && callArgs.length > 0) msg = String.valueOf(callArgs[0]);
                    PjbClientMod.LOGGER.error("[{}] {}", loggerName, msg);
                    return Map.of("status", "ok");
                });

                return inner;
            });

            // menu() -> returns a menu proxy with methods to add components and open/close
            globals.putIfAbsent("menu", (Function<Object[], Object>) args -> {
                String title = args.length > 0 && args[0] != null ? String.valueOf(args[0]) : "";
                double width = args.length > 1 && args[1] instanceof Number ? ((Number) args[1]).doubleValue() : 0.3;
                double height = args.length > 2 && args[2] instanceof Number ? ((Number) args[2]).doubleValue() : 0.3;
                boolean modal = args.length > 3 && args[3] instanceof Boolean ? (Boolean) args[3] : false;
                String menuHandle = runtime.createMenu(title, width, height, modal);
                Map<String, Object> proxy = new LinkedHashMap<>();
                proxy.put("handle", menuHandle);

                proxy.put("add_button", (Function<Object[], Object>) (decArgs) -> {
                    String text = decArgs.length > 0 && decArgs[0] != null ? String.valueOf(decArgs[0]) : "";
                    double x = decArgs.length > 1 && decArgs[1] instanceof Number ? ((Number) decArgs[1]).doubleValue() : 0.0;
                    double y = decArgs.length > 2 && decArgs[2] instanceof Number ? ((Number) decArgs[2]).doubleValue() : 0.0;
                    double w = decArgs.length > 3 && decArgs[3] instanceof Number ? ((Number) decArgs[3]).doubleValue() : 1.0;
                    double h = decArgs.length > 4 && decArgs[4] instanceof Number ? ((Number) decArgs[4]).doubleValue() : 0.05;
                    String comp = runtime.addButtonInternal(menuHandle, text, x, y, w, h);
                    return (Function<Object[], Object>) (fnArgs) -> {
                        Object fnObj = fnArgs.length > 0 ? fnArgs[0] : null;
                        Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers");
                        if (handlers == null) { handlers = new LinkedHashMap<>(); script.runtimeState().put("event_handlers", handlers); }
                        handlers.computeIfAbsent("menu_click", k -> new ArrayList<>()).add(new HandlerRecord(fnObj, List.of(comp)));
                        return fnObj;
                    };
                });

                proxy.put("add_label", (Function<Object[], Object>) (decArgs) -> {
                    String text = decArgs.length > 0 && decArgs[0] != null ? String.valueOf(decArgs[0]) : "";
                    double x = decArgs.length > 1 && decArgs[1] instanceof Number ? ((Number) decArgs[1]).doubleValue() : 0.0;
                    double y = decArgs.length > 2 && decArgs[2] instanceof Number ? ((Number) decArgs[2]).doubleValue() : 0.0;
                    double w = decArgs.length > 3 && decArgs[3] instanceof Number ? ((Number) decArgs[3]).doubleValue() : 1.0;
                    double h = decArgs.length > 4 && decArgs[4] instanceof Number ? ((Number) decArgs[4]).doubleValue() : 0.05;
                    String comp = runtime.addLabelInternal(menuHandle, text, x, y, w, h);
                    return (Function<Object[], Object>) (fnArgs) -> { Object fnObj = fnArgs.length > 0 ? fnArgs[0] : null; Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers"); if (handlers == null) { handlers = new LinkedHashMap<>(); script.runtimeState().put("event_handlers", handlers); } handlers.computeIfAbsent("menu_click", k -> new ArrayList<>()).add(new HandlerRecord(fnObj, List.of(comp))); return fnObj; };
                });

                proxy.put("add_checkbox", (Function<Object[], Object>) (decArgs) -> {
                    boolean checked = decArgs.length > 0 && decArgs[0] instanceof Boolean ? (Boolean) decArgs[0] : false;
                    double x = decArgs.length > 1 && decArgs[1] instanceof Number ? ((Number) decArgs[1]).doubleValue() : 0.0;
                    double y = decArgs.length > 2 && decArgs[2] instanceof Number ? ((Number) decArgs[2]).doubleValue() : 0.0;
                    double w = decArgs.length > 3 && decArgs[3] instanceof Number ? ((Number) decArgs[3]).doubleValue() : 0.05;
                    double h = decArgs.length > 4 && decArgs[4] instanceof Number ? ((Number) decArgs[4]).doubleValue() : 0.05;
                    String comp = runtime.addCheckboxInternal(menuHandle, checked, x, y, w, h);
                    return (Function<Object[], Object>) (fnArgs) -> { Object fnObj = fnArgs.length > 0 ? fnArgs[0] : null; Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers"); if (handlers == null) { handlers = new LinkedHashMap<>(); script.runtimeState().put("event_handlers", handlers); } handlers.computeIfAbsent("menu_click", k -> new ArrayList<>()).add(new HandlerRecord(fnObj, List.of(comp))); return fnObj; };
                });

                proxy.put("add_slider", (Function<Object[], Object>) (decArgs) -> {
                    double min = decArgs.length > 0 && decArgs[0] instanceof Number ? ((Number) decArgs[0]).doubleValue() : 0.0;
                    double max = decArgs.length > 1 && decArgs[1] instanceof Number ? ((Number) decArgs[1]).doubleValue() : 1.0;
                    double value = decArgs.length > 2 && decArgs[2] instanceof Number ? ((Number) decArgs[2]).doubleValue() : min;
                    boolean vertical = decArgs.length > 3 && decArgs[3] instanceof Boolean ? (Boolean) decArgs[3] : false;
                    double x = decArgs.length > 4 && decArgs[4] instanceof Number ? ((Number) decArgs[4]).doubleValue() : 0.0;
                    double y = decArgs.length > 5 && decArgs[5] instanceof Number ? ((Number) decArgs[5]).doubleValue() : 0.0;
                    double w = decArgs.length > 6 && decArgs[6] instanceof Number ? ((Number) decArgs[6]).doubleValue() : 1.0;
                    double h = decArgs.length > 7 && decArgs[7] instanceof Number ? ((Number) decArgs[7]).doubleValue() : 0.05;
                    String comp = runtime.addSliderInternal(menuHandle, min, max, value, vertical, x, y, w, h);
                    return (Function<Object[], Object>) (fnArgs) -> { Object fnObj = fnArgs.length > 0 ? fnArgs[0] : null; Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers"); if (handlers == null) { handlers = new LinkedHashMap<>(); script.runtimeState().put("event_handlers", handlers); } handlers.computeIfAbsent("menu_click", k -> new ArrayList<>()).add(new HandlerRecord(fnObj, List.of(comp))); return fnObj; };
                });

                proxy.put("add_textbox", (Function<Object[], Object>) (decArgs) -> {
                    String text = decArgs.length > 0 && decArgs[0] != null ? String.valueOf(decArgs[0]) : "";
                    double x = decArgs.length > 1 && decArgs[1] instanceof Number ? ((Number) decArgs[1]).doubleValue() : 0.0;
                    double y = decArgs.length > 2 && decArgs[2] instanceof Number ? ((Number) decArgs[2]).doubleValue() : 0.0;
                    double w = decArgs.length > 3 && decArgs[3] instanceof Number ? ((Number) decArgs[3]).doubleValue() : 1.0;
                    double h = decArgs.length > 4 && decArgs[4] instanceof Number ? ((Number) decArgs[4]).doubleValue() : 0.05;
                    String comp = runtime.addTextBoxInternal(menuHandle, text, x, y, w, h);
                    return (Function<Object[], Object>) (fnArgs) -> { Object fnObj = fnArgs.length > 0 ? fnArgs[0] : null; Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers"); if (handlers == null) { handlers = new LinkedHashMap<>(); script.runtimeState().put("event_handlers", handlers); } handlers.computeIfAbsent("menu_click", k -> new ArrayList<>()).add(new HandlerRecord(fnObj, List.of(comp))); return fnObj; };
                });

                proxy.put("add_progress", (Function<Object[], Object>) (decArgs) -> {
                    double progress = decArgs.length > 0 && decArgs[0] instanceof Number ? ((Number) decArgs[0]).doubleValue() : 0.0;
                    double x = decArgs.length > 1 && decArgs[1] instanceof Number ? ((Number) decArgs[1]).doubleValue() : 0.0;
                    double y = decArgs.length > 2 && decArgs[2] instanceof Number ? ((Number) decArgs[2]).doubleValue() : 0.0;
                    double w = decArgs.length > 3 && decArgs[3] instanceof Number ? ((Number) decArgs[3]).doubleValue() : 1.0;
                    double h = decArgs.length > 4 && decArgs[4] instanceof Number ? ((Number) decArgs[4]).doubleValue() : 0.05;
                    String comp = runtime.addProgressInternal(menuHandle, progress, x, y, w, h);
                    return (Function<Object[], Object>) (fnArgs) -> { Object fnObj = fnArgs.length > 0 ? fnArgs[0] : null; Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers"); if (handlers == null) { handlers = new LinkedHashMap<>(); script.runtimeState().put("event_handlers", handlers); } handlers.computeIfAbsent("menu_click", k -> new ArrayList<>()).add(new HandlerRecord(fnObj, List.of(comp))); return fnObj; };
                });

                proxy.put("add_dropdown", (Function<Object[], Object>) (decArgs) -> {
                    List<String> items = new ArrayList<>();
                    if (decArgs.length > 0 && decArgs[0] instanceof List<?> l) for (Object o : l) items.add(String.valueOf(o));
                    int sel = decArgs.length > 1 && decArgs[1] instanceof Number ? ((Number) decArgs[1]).intValue() : 0;
                    double x = decArgs.length > 2 && decArgs[2] instanceof Number ? ((Number) decArgs[2]).doubleValue() : 0.0;
                    double y = decArgs.length > 3 && decArgs[3] instanceof Number ? ((Number) decArgs[3]).doubleValue() : 0.0;
                    double w = decArgs.length > 4 && decArgs[4] instanceof Number ? ((Number) decArgs[4]).doubleValue() : 1.0;
                    double h = decArgs.length > 5 && decArgs[5] instanceof Number ? ((Number) decArgs[5]).doubleValue() : 0.05;
                    String comp = runtime.addDropdownInternal(menuHandle, items, sel, x, y, w, h);
                    return (Function<Object[], Object>) (fnArgs) -> { Object fnObj = fnArgs.length > 0 ? fnArgs[0] : null; Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers"); if (handlers == null) { handlers = new LinkedHashMap<>(); script.runtimeState().put("event_handlers", handlers); } handlers.computeIfAbsent("menu_click", k -> new ArrayList<>()).add(new HandlerRecord(fnObj, List.of(comp))); return fnObj; };
                });

                proxy.put("add_listbox", (Function<Object[], Object>) (decArgs) -> {
                    List<String> items = new ArrayList<>();
                    if (decArgs.length > 0 && decArgs[0] instanceof List<?> l) for (Object o : l) items.add(String.valueOf(o));
                    int sel = decArgs.length > 1 && decArgs[1] instanceof Number ? ((Number) decArgs[1]).intValue() : 0;
                    double x = decArgs.length > 2 && decArgs[2] instanceof Number ? ((Number) decArgs[2]).doubleValue() : 0.0;
                    double y = decArgs.length > 3 && decArgs[3] instanceof Number ? ((Number) decArgs[3]).doubleValue() : 0.0;
                    double w = decArgs.length > 4 && decArgs[4] instanceof Number ? ((Number) decArgs[4]).doubleValue() : 1.0;
                    double h = decArgs.length > 5 && decArgs[5] instanceof Number ? ((Number) decArgs[5]).doubleValue() : 0.2;
                    String comp = runtime.addListBoxInternal(menuHandle, items, sel, x, y, w, h);
                    return (Function<Object[], Object>) (fnArgs) -> { Object fnObj = fnArgs.length > 0 ? fnArgs[0] : null; Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers"); if (handlers == null) { handlers = new LinkedHashMap<>(); script.runtimeState().put("event_handlers", handlers); } handlers.computeIfAbsent("menu_click", k -> new ArrayList<>()).add(new HandlerRecord(fnObj, List.of(comp))); return fnObj; };
                });

                proxy.put("add_image", (Function<Object[], Object>) (decArgs) -> {
                    Object tex = decArgs.length > 0 ? decArgs[0] : null;
                    double x = decArgs.length > 1 && decArgs[1] instanceof Number ? ((Number) decArgs[1]).doubleValue() : 0.0;
                    double y = decArgs.length > 2 && decArgs[2] instanceof Number ? ((Number) decArgs[2]).doubleValue() : 0.0;
                    double w = decArgs.length > 3 && decArgs[3] instanceof Number ? ((Number) decArgs[3]).doubleValue() : 0.2;
                    double h = decArgs.length > 4 && decArgs[4] instanceof Number ? ((Number) decArgs[4]).doubleValue() : 0.2;
                    String comp = runtime.addImageInternal(menuHandle, tex, x, y, w, h);
                    return (Function<Object[], Object>) (fnArgs) -> { Object fnObj = fnArgs.length > 0 ? fnArgs[0] : null; Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers"); if (handlers == null) { handlers = new LinkedHashMap<>(); script.runtimeState().put("event_handlers", handlers); } handlers.computeIfAbsent("menu_click", k -> new ArrayList<>()).add(new HandlerRecord(fnObj, List.of(comp))); return fnObj; };
                });

                proxy.put("add_icon_button", (Function<Object[], Object>) (decArgs) -> {
                    Object tex = decArgs.length > 0 ? decArgs[0] : null;
                    String text = decArgs.length > 1 && decArgs[1] != null ? String.valueOf(decArgs[1]) : "";
                    double x = decArgs.length > 2 && decArgs[2] instanceof Number ? ((Number) decArgs[2]).doubleValue() : 0.0;
                    double y = decArgs.length > 3 && decArgs[3] instanceof Number ? ((Number) decArgs[3]).doubleValue() : 0.0;
                    double w = decArgs.length > 4 && decArgs[4] instanceof Number ? ((Number) decArgs[4]).doubleValue() : 0.1;
                    double h = decArgs.length > 5 && decArgs[5] instanceof Number ? ((Number) decArgs[5]).doubleValue() : 0.05;
                    String comp = runtime.addIconButtonInternal(menuHandle, tex, text, x, y, w, h);
                    return (Function<Object[], Object>) (fnArgs) -> { Object fnObj = fnArgs.length > 0 ? fnArgs[0] : null; Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers"); if (handlers == null) { handlers = new LinkedHashMap<>(); script.runtimeState().put("event_handlers", handlers); } handlers.computeIfAbsent("menu_click", k -> new ArrayList<>()).add(new HandlerRecord(fnObj, List.of(comp))); return fnObj; };
                });

                proxy.put("add_toggle", (Function<Object[], Object>) (decArgs) -> {
                    boolean on = decArgs.length > 0 && decArgs[0] instanceof Boolean ? (Boolean) decArgs[0] : false;
                    double x = decArgs.length > 1 && decArgs[1] instanceof Number ? ((Number) decArgs[1]).doubleValue() : 0.0;
                    double y = decArgs.length > 2 && decArgs[2] instanceof Number ? ((Number) decArgs[2]).doubleValue() : 0.0;
                    double w = decArgs.length > 3 && decArgs[3] instanceof Number ? ((Number) decArgs[3]).doubleValue() : 0.05;
                    double h = decArgs.length > 4 && decArgs[4] instanceof Number ? ((Number) decArgs[4]).doubleValue() : 0.025;
                    String comp = runtime.addToggleInternal(menuHandle, on, x, y, w, h);
                    return (Function<Object[], Object>) (fnArgs) -> { Object fnObj = fnArgs.length > 0 ? fnArgs[0] : null; Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers"); if (handlers == null) { handlers = new LinkedHashMap<>(); script.runtimeState().put("event_handlers", handlers); } handlers.computeIfAbsent("menu_click", k -> new ArrayList<>()).add(new HandlerRecord(fnObj, List.of(comp))); return fnObj; };
                });

                proxy.put("add_spinner", (Function<Object[], Object>) (decArgs) -> {
                    double min = decArgs.length > 0 && decArgs[0] instanceof Number ? ((Number) decArgs[0]).doubleValue() : 0.0;
                    double max = decArgs.length > 1 && decArgs[1] instanceof Number ? ((Number) decArgs[1]).doubleValue() : 10.0;
                    double step = decArgs.length > 2 && decArgs[2] instanceof Number ? ((Number) decArgs[2]).doubleValue() : 1.0;
                    double value = decArgs.length > 3 && decArgs[3] instanceof Number ? ((Number) decArgs[3]).doubleValue() : min;
                    double x = decArgs.length > 4 && decArgs[4] instanceof Number ? ((Number) decArgs[4]).doubleValue() : 0.0;
                    double y = decArgs.length > 5 && decArgs[5] instanceof Number ? ((Number) decArgs[5]).doubleValue() : 0.0;
                    double w = decArgs.length > 6 && decArgs[6] instanceof Number ? ((Number) decArgs[6]).doubleValue() : 0.1;
                    double h = decArgs.length > 7 && decArgs[7] instanceof Number ? ((Number) decArgs[7]).doubleValue() : 0.05;
                    String comp = runtime.addSpinnerInternal(menuHandle, min, max, step, value, x, y, w, h);
                    return (Function<Object[], Object>) (fnArgs) -> { Object fnObj = fnArgs.length > 0 ? fnArgs[0] : null; Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers"); if (handlers == null) { handlers = new LinkedHashMap<>(); script.runtimeState().put("event_handlers", handlers); } handlers.computeIfAbsent("menu_click", k -> new ArrayList<>()).add(new HandlerRecord(fnObj, List.of(comp))); return fnObj; };
                });

                proxy.put("add_colorpicker", (Function<Object[], Object>) (decArgs) -> {
                    int c = decArgs.length > 0 && decArgs[0] instanceof Number ? ((Number) decArgs[0]).intValue() : 0xFFFFFF;
                    double x = decArgs.length > 1 && decArgs[1] instanceof Number ? ((Number) decArgs[1]).doubleValue() : 0.0;
                    double y = decArgs.length > 2 && decArgs[2] instanceof Number ? ((Number) decArgs[2]).doubleValue() : 0.0;
                    double w = decArgs.length > 3 && decArgs[3] instanceof Number ? ((Number) decArgs[3]).doubleValue() : 0.12;
                    double h = decArgs.length > 4 && decArgs[4] instanceof Number ? ((Number) decArgs[4]).doubleValue() : 0.08;
                    String comp = runtime.addColorPickerInternal(menuHandle, c, x, y, w, h);
                    return (Function<Object[], Object>) (fnArgs) -> { Object fnObj = fnArgs.length > 0 ? fnArgs[0] : null; Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers"); if (handlers == null) { handlers = new LinkedHashMap<>(); script.runtimeState().put("event_handlers", handlers); } handlers.computeIfAbsent("menu_click", k -> new ArrayList<>()).add(new HandlerRecord(fnObj, List.of(comp))); return fnObj; };
                });

                proxy.put("add_canvas", (Function<Object[], Object>) (decArgs) -> {
                    double x = decArgs.length > 0 && decArgs[0] instanceof Number ? ((Number) decArgs[0]).doubleValue() : 0.0;
                    double y = decArgs.length > 1 && decArgs[1] instanceof Number ? ((Number) decArgs[1]).doubleValue() : 0.0;
                    double w = decArgs.length > 2 && decArgs[2] instanceof Number ? ((Number) decArgs[2]).doubleValue() : 0.3;
                    double h = decArgs.length > 3 && decArgs[3] instanceof Number ? ((Number) decArgs[3]).doubleValue() : 0.2;
                    String comp = runtime.addCanvasInternal(menuHandle, x, y, w, h);
                    return (Function<Object[], Object>) (fnArgs) -> { Object fnObj = fnArgs.length > 0 ? fnArgs[0] : null; Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers"); if (handlers == null) { handlers = new LinkedHashMap<>(); script.runtimeState().put("event_handlers", handlers); } handlers.computeIfAbsent("menu_click", k -> new ArrayList<>()).add(new HandlerRecord(fnObj, List.of(comp))); return fnObj; };
                });

                proxy.put("add_tabs", (Function<Object[], Object>) (decArgs) -> {
                    List<String> tabs = new ArrayList<>(); if (decArgs.length > 0 && decArgs[0] instanceof List<?> l) for (Object o : l) tabs.add(String.valueOf(o));
                    int sel = decArgs.length > 1 && decArgs[1] instanceof Number ? ((Number) decArgs[1]).intValue() : 0;
                    double x = decArgs.length > 2 && decArgs[2] instanceof Number ? ((Number) decArgs[2]).doubleValue() : 0.0;
                    double y = decArgs.length > 3 && decArgs[3] instanceof Number ? ((Number) decArgs[3]).doubleValue() : 0.0;
                    double w = decArgs.length > 4 && decArgs[4] instanceof Number ? ((Number) decArgs[4]).doubleValue() : 0.5;
                    double h = decArgs.length > 5 && decArgs[5] instanceof Number ? ((Number) decArgs[5]).doubleValue() : 0.2;
                    String comp = runtime.addTabsInternal(menuHandle, tabs, sel, x, y, w, h);
                    return (Function<Object[], Object>) (fnArgs) -> { Object fnObj = fnArgs.length > 0 ? fnArgs[0] : null; Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers"); if (handlers == null) { handlers = new LinkedHashMap<>(); script.runtimeState().put("event_handlers", handlers); } handlers.computeIfAbsent("menu_click", k -> new ArrayList<>()).add(new HandlerRecord(fnObj, List.of(comp))); return fnObj; };
                });

                proxy.put("add_panel", (Function<Object[], Object>) (decArgs) -> {
                    double x = decArgs.length > 0 && decArgs[0] instanceof Number ? ((Number) decArgs[0]).doubleValue() : 0.0;
                    double y = decArgs.length > 1 && decArgs[1] instanceof Number ? ((Number) decArgs[1]).doubleValue() : 0.0;
                    double w = decArgs.length > 2 && decArgs[2] instanceof Number ? ((Number) decArgs[2]).doubleValue() : 0.4;
                    double h = decArgs.length > 3 && decArgs[3] instanceof Number ? ((Number) decArgs[3]).doubleValue() : 0.3;
                    String comp = runtime.addPanelInternal(menuHandle, x, y, w, h);
                    return (Function<Object[], Object>) (fnArgs) -> { Object fnObj = fnArgs.length > 0 ? fnArgs[0] : null; Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers"); if (handlers == null) { handlers = new LinkedHashMap<>(); script.runtimeState().put("event_handlers", handlers); } handlers.computeIfAbsent("menu_click", k -> new ArrayList<>()).add(new HandlerRecord(fnObj, List.of(comp))); return fnObj; };
                });

                proxy.put("add_tooltip", (Function<Object[], Object>) (decArgs) -> {
                    String target = decArgs.length > 0 && decArgs[0] != null ? String.valueOf(decArgs[0]) : null;
                    String text = decArgs.length > 1 && decArgs[1] != null ? String.valueOf(decArgs[1]) : null;
                    if (target != null) runtime.setTooltipForComponent(target, text);
                    return Map.of("status", "ok");
                });

                proxy.put("open", (Function<Object[], Object>) (openArgs) -> {
                    double px = openArgs.length > 0 && openArgs[0] instanceof Number ? ((Number) openArgs[0]).doubleValue() : 0.5;
                    double py = openArgs.length > 1 && openArgs[1] instanceof Number ? ((Number) openArgs[1]).doubleValue() : 0.5;
                    boolean free = openArgs.length > 2 && openArgs[2] instanceof Boolean ? (Boolean) openArgs[2] : false;
                    runtime.openMenu(menuHandle, px, py, free);
                    return Map.of("status", "ok");
                });

                proxy.put("close", (Function<Object[], Object>) (closeArgs) -> { runtime.closeMenu(menuHandle, true); return Map.of("status", "ok"); });

                return proxy;
            });
        }

        void execProgram(Program program) {
            try {
                for (Stmt s : program.body) execStmt(s);
            } catch (ReturnControl rc) {
                // ignore top-level returns
            }
            // If an error was recorded during execution, surface it to console and chat.
            Object lastErr = script.runtimeState().get("last_error");
            if (lastErr != null) {
                String emsg = String.valueOf(lastErr);
                PjbClientMod.LOGGER.warn("Script runtime error ({}): {}", script, emsg);
                try {
                    MinecraftClient mc = MinecraftClient.getInstance();
                    if (mc != null && mc.player != null && mc.inGameHud != null) {
                        mc.inGameHud.getChatHud().addMessage(Text.of("Script error: " + emsg));
                    }
                } catch (Throwable ignore) {}
                script.runtimeState().remove("last_error");
            }
        }

        void execEvent(Program program, String eventName, Object payload, String channel) {
            // Prefer registered handlers from runtime state (registered during program init)
            Object handlersObj = script.runtimeState().get("event_handlers");
            if (handlersObj instanceof Map<?, ?> handlersMap) {
                Object listObj = ((Map<?, ?>) handlersMap).get(eventName);
                if (listObj instanceof List<?> list) {
                    try {
                        PjbClientMod.LOGGER.info("execEvent: script={} event={} handlers={} payload={} channel={}", script.name(), eventName, list.size(), payload, channel);
                    } catch (Throwable ignored) {}
                    for (Object rec : list) {
                        Object handler = rec;
                        List<String> evArgs = List.of();
                        if (rec instanceof HandlerRecord hr) { handler = hr.handler; evArgs = hr.eventArgs; }

                        // If handler requested channel filtering and a channel is present, enforce it
                        try {
                            if (!evArgs.isEmpty() && channel != null && !evArgs.contains(channel)) continue;

                            List<Object> posArgs = new ArrayList<>();
                            if (payload != null) posArgs.add(payload);

                            if (handler instanceof FunctionValue fv) callUserFunction(fv, posArgs, new LinkedHashMap<>());
                            else if (handler instanceof Function) {
                                @SuppressWarnings("unchecked")
                                Function<Object[], Object> fn = (Function<Object[], Object>) handler;
                                fn.apply(posArgs.toArray());
                            }
                        } catch (ReturnControl rc) {
                            // ignore
                        } catch (ThrowControl tc) {
                            script.runtimeState().put("last_error", errText(tc.value));
                        } catch (Throwable ex) {
                            script.runtimeState().put("last_error", errText(ex));
                        }
                    }
                    return;
                }
            }

            // Fallback: find EventStmt nodes in AST (legacy)
            for (Stmt s : program.body) {
                if (s instanceof EventStmt es) {
                    if (Objects.equals(es.eventName, eventName)) {
                        // Legacy fallback: execute the body directly. If the EventStmt
                        // declared callback params, bind the payload to the first param
                        // name in a temporary frame.
                        if (payload == null || es.params == null || es.params.isEmpty()) {
                            for (Stmt st : es.body) execStmt(st);
                        } else {
                            Map<String,Object> oldGlobals = new HashMap<>(globals);
                            try {
                                globals.put(es.params.get(0), payload);
                                for (Stmt st : es.body) execStmt(st);
                            } finally {
                                globals.clear(); globals.putAll(oldGlobals);
                            }
                        }
                    }
                }
            }
                // If an error was recorded during event handling, surface it to console and chat.
                Object lastErr = script.runtimeState().get("last_error");
                if (lastErr != null) {
                    String emsg = String.valueOf(lastErr);
                    PjbClientMod.LOGGER.warn("Script event error ({} @ {}): {}", script, eventName, emsg);
                    try {
                        MinecraftClient mc = MinecraftClient.getInstance();
                        if (mc != null && mc.player != null && mc.inGameHud != null) {
                            mc.inGameHud.getChatHud().addMessage(Text.of("Script event error: " + emsg));
                        }
                    } catch (Throwable ignore) {}
                    script.runtimeState().remove("last_error");
                }
        }

        private void execStmt(Stmt s) {
            try {
                if (s instanceof ExprStmt es) eval(es.expr);
                else if (s instanceof AssignStmt as) { Object val = eval(as.value); globals.put(as.target, val); }
                else if (s instanceof FuncDefStmt fd) {
                    FunctionValue fv = new FunctionValue(fd.name, fd.params, fd.body, globals);
                    Object finalFn = fv;
                    // apply decorators (bottom-most first)
                    if (fd.decorators != null && !fd.decorators.isEmpty()) {
                        for (int di = fd.decorators.size() - 1; di >= 0; di--) {
                            DecoratorNode dn = fd.decorators.get(di);
                            Object decoratorFn = eval(dn.target);
                            if (decoratorFn == null) throw new ScriptRuntimeException("Decorator not found");
                            List<Object> decArgs = new ArrayList<>();
                            for (Expr ae : dn.args) decArgs.add(eval(ae));
                            Object factory = null;
                            if (decoratorFn instanceof FunctionValue dv) factory = callUserFunction(dv, decArgs, new LinkedHashMap<>());
                            else if (decoratorFn instanceof Function) {
                                @SuppressWarnings("unchecked")
                                Function<Object[], Object> jf = (Function<Object[], Object>) decoratorFn;
                                factory = jf.apply(decArgs.toArray());
                            } else throw new ScriptRuntimeException("Decorator is not callable");

                            if (factory instanceof FunctionValue fvFactory) finalFn = callUserFunction(fvFactory, List.of(finalFn), new LinkedHashMap<>());
                            else if (factory instanceof Function) {
                                @SuppressWarnings("unchecked")
                                Function<Object[], Object> jfac = (Function<Object[], Object>) factory;
                                finalFn = jfac.apply(new Object[]{finalFn});
                            } else {
                                finalFn = factory;
                            }
                        }
                    }
                    globals.put(fd.name, finalFn);
                } else if (s instanceof IfStmt is) {
                    Object c = eval(is.cond); if (isTruthy(c)) { for (Stmt st : is.thenBlock) execStmt(st); } else if (is.elseBlock != null) { for (Stmt st : is.elseBlock) execStmt(st); }
                } else if (s instanceof WhileStmt ws) { while (isTruthy(eval(ws.cond))) { for (Stmt st : ws.body) execStmt(st); } }
                else if (s instanceof ForStmt fs) {
                    Object it = eval(fs.iterable);
                    if (it instanceof List<?> list) { for (Object item : list) { globals.put(fs.var, item); for (Stmt st : fs.body) execStmt(st); } }
                } else if (s instanceof ReturnStmt rs) { Object v = rs.value == null ? null : eval(rs.value); throw new ReturnControl(v); }
                else if (s instanceof ThrowStmt ts) { Object v = eval(ts.value); throw new ThrowControl(v); }
                else if (s instanceof ImportStmt is2) {
                    String path = is2.path;
                    ClientRuntime.RegisteredScript other = runtime.scripts().get(path);
                    if (other == null) other = runtime.scripts().get(path + ".py");
                    if (other == null) {
                        throw new ScriptRuntimeException("Module not found: " + path);
                    }

                    Object cached = other.runtimeState().get("module_exports");
                    if (cached instanceof Map<?, ?>) {
                        globals.put(is2.alias == null ? path : is2.alias, cached);
                    } else {
                        if (Boolean.TRUE.equals(other.runtimeState().get("importing"))) {
                            globals.put(path, Map.of());
                        } else {
                            other.runtimeState().put("importing", true);
                            Object astObj = other.runtimeState().get("ast");
                            if (!(astObj instanceof Program modProg)) {
                                throw new ScriptRuntimeException("Module " + path + " has no AST");
                            }
                            Interpreter moduleInterp = new Interpreter(runtime, other);
                            moduleInterp.execProgram(modProg);
                            Map<String, Object> exports = new LinkedHashMap<>();
                            Object mg = other.runtimeState().get("globals");
                            if (mg instanceof Map<?, ?> mgm) {
                                for (Map.Entry<?, ?> en : mgm.entrySet()) exports.put(String.valueOf(en.getKey()), en.getValue());
                            }
                            other.runtimeState().put("module_exports", exports);
                            other.runtimeState().put("importing", false);
                            globals.put(is2.alias == null ? path : is2.alias, exports);
                        }
                    }
                }
                else if (s instanceof EventStmt es) {
                    // create handler function and register into runtime state
                    String handlerName = runtime.newHandle("handler");
                    List<Param> handlerParams = new ArrayList<>();
                    if (es.params != null && !es.params.isEmpty()) {
                        for (String pn : es.params) handlerParams.add(new Param(pn, null));
                    }
                    FunctionValue hv = new FunctionValue(handlerName, handlerParams, es.body, globals);
                    Object finalHandler = hv;
                    if (es.decorators != null && !es.decorators.isEmpty()) {
                        for (int di = es.decorators.size() - 1; di >= 0; di--) {
                            DecoratorNode dn = es.decorators.get(di);
                            Object decoratorFn = eval(dn.target);
                            if (decoratorFn == null) throw new ScriptRuntimeException("Decorator not found");
                            List<Object> decArgs = new ArrayList<>();
                            for (Expr ae : dn.args) decArgs.add(eval(ae));
                            Object factory = null;
                            if (decoratorFn instanceof FunctionValue dv) factory = callUserFunction(dv, decArgs, new LinkedHashMap<>());
                            else if (decoratorFn instanceof Function) {
                                @SuppressWarnings("unchecked")
                                Function<Object[], Object> jf = (Function<Object[], Object>) decoratorFn;
                                factory = jf.apply(decArgs.toArray());
                            } else throw new ScriptRuntimeException("Decorator is not callable");

                            if (factory instanceof FunctionValue fvFactory) finalHandler = callUserFunction(fvFactory, List.of(finalHandler), new LinkedHashMap<>());
                            else if (factory instanceof Function) {
                                @SuppressWarnings("unchecked")
                                Function<Object[], Object> jfac = (Function<Object[], Object>) factory;
                                finalHandler = jfac.apply(new Object[]{finalHandler});
                            } else {
                                finalHandler = factory;
                            }
                        }
                    }

                    Map<String, List<Object>> handlers = (Map<String, List<Object>>) script.runtimeState().get("event_handlers");
                    if (handlers == null) {
                        handlers = new LinkedHashMap<>();
                        script.runtimeState().put("event_handlers", handlers);
                    }
                    handlers.computeIfAbsent(es.eventName == null ? "" : es.eventName, k -> new ArrayList<>()).add(new HandlerRecord(finalHandler, es.eventArgs));
                    // Auto-subscribe runtime hooks for network custom receive events
                    try {
                        if ("custom_recv".equals(es.eventName)) {
                            Object declared = script.runtimeState().get("declared_capabilities");
                            if (declared instanceof List<?> caps) {
                                for (Object c : caps) {
                                    if ("event.network.custom_recv".equals(String.valueOf(c))) {
                                        runtime.setNetworkCustomRecvSubscribed(true);
                                        break;
                                    }
                                }
                            }
                        }
                    } catch (Throwable ignored) {}
                }
                else if (s instanceof StructDefStmt) { globals.put(((StructDefStmt) s).name, ((StructDefStmt) s)); }
                else if (s instanceof TryStmt t) {
                    try { for (Stmt st : t.tryBlock) execStmt(st); } catch (ThrowControl tc) { globals.put(t.exVar, tc.value); for (Stmt st : t.exceptBlock) execStmt(st); }
                }
            } catch (ReturnControl rc) { throw rc; }
            catch (ThrowControl tc) { throw tc; }
            catch (RuntimeException re) { script.runtimeState().put("last_error", errText(re)); }
            catch (Throwable ex) { script.runtimeState().put("last_error", errText(ex)); }
        }

        private Object eval(Expr e) {
            try {
                if (e instanceof LiteralExpr le) return le.value;
                if (e instanceof FStringExpr fe) return interpFString(fe.value);
                if (e instanceof VarExpr ve) return globals.get(ve.name);
                if (e instanceof ListExpr le) {
                    List<Object> out = new ArrayList<>(); for (Expr it : le.items) out.add(eval(it)); return out;
                }
                if (e instanceof DictExpr de) {
                    Map<String, Object> m = new LinkedHashMap<>(); for (Map.Entry<String, Expr> en : de.map.entrySet()) m.put(en.getKey(), eval(en.getValue())); return m;
                }
                if (e instanceof BinaryExpr be) {
                        Object a = eval(be.left); Object b = eval(be.right);
                        String op = be.op;
                        if ("+".equals(op)) {
                            if (a instanceof Number && b instanceof Number) {
                                Number na = (Number) a; Number nb = (Number) b;
                                // Preserve integer types when both operands are integral
                                boolean aInt = na.doubleValue() == Math.rint(na.doubleValue());
                                boolean bInt = nb.doubleValue() == Math.rint(nb.doubleValue());
                                if (aInt && bInt) {
                                    long sum = na.longValue() + nb.longValue();
                                    if (sum <= Integer.MAX_VALUE && sum >= Integer.MIN_VALUE) return (int) sum;
                                    return sum;
                                }
                                return na.doubleValue() + nb.doubleValue();
                            }
                            return String.valueOf(a) + String.valueOf(b);
                        } else if ("-".equals(op)) {
                            if (a instanceof Number && b instanceof Number) {
                                Number na = (Number)a, nb = (Number)b;
                                boolean aInt = na.doubleValue() == Math.rint(na.doubleValue());
                                boolean bInt = nb.doubleValue() == Math.rint(nb.doubleValue());
                                if (aInt && bInt) {
                                    long r = na.longValue() - nb.longValue();
                                    if (r <= Integer.MAX_VALUE && r >= Integer.MIN_VALUE) return (int) r;
                                    return r;
                                }
                                return na.doubleValue() - nb.doubleValue();
                            }
                            return null;
                        } else if ("*".equals(op)) {
                            if (a instanceof Number && b instanceof Number) {
                                Number na = (Number)a, nb = (Number)b;
                                boolean aInt = na.doubleValue() == Math.rint(na.doubleValue());
                                boolean bInt = nb.doubleValue() == Math.rint(nb.doubleValue());
                                if (aInt && bInt) {
                                    long r = na.longValue() * nb.longValue();
                                    if (r <= Integer.MAX_VALUE && r >= Integer.MIN_VALUE) return (int) r;
                                    return r;
                                }
                                return na.doubleValue() * nb.doubleValue();
                            }
                            return null;
                        } else if ("/".equals(op)) {
                            return ((Number)a).doubleValue() / ((Number)b).doubleValue();
                        } else if ("%".equals(op)) {
                            if (a instanceof Number && b instanceof Number) {
                                Number na = (Number)a, nb = (Number)b;
                                boolean aInt = na.doubleValue() == Math.rint(na.doubleValue());
                                boolean bInt = nb.doubleValue() == Math.rint(nb.doubleValue());
                                if (aInt && bInt) {
                                    long r = na.longValue() % nb.longValue();
                                    if (r <= Integer.MAX_VALUE && r >= Integer.MIN_VALUE) return (int) r;
                                    return r;
                                }
                                return na.doubleValue() % nb.doubleValue();
                            }
                            return null;
                        } else if ("==".equals(op)) return Objects.equals(a,b);
                        else if ("!=".equals(op)) return !Objects.equals(a,b);
                        else if ("<".equals(op)) return ((Number)a).doubleValue() < ((Number)b).doubleValue();
                        else if (">".equals(op)) return ((Number)a).doubleValue() > ((Number)b).doubleValue();
                        else if ("<=".equals(op)) return ((Number)a).doubleValue() <= ((Number)b).doubleValue();
                        else if (">=".equals(op)) return ((Number)a).doubleValue() >= ((Number)b).doubleValue();
                        else if ("and".equals(op)) return isTruthy(a) && isTruthy(b);
                        else if ("or".equals(op)) return isTruthy(a) || isTruthy(b);
                    }
                if (e instanceof UnaryExpr ue) {
                    Object v = eval(ue.right); if ("-".equals(ue.op)) return -((Number)v).doubleValue(); if ("not".equals(ue.op)) return !isTruthy(v);
                }
                if (e instanceof CallExpr ce) {
                    // If callee is a dotted attribute expression, try to resolve it in the runtime globals
                    if (ce.callee instanceof AttrExpr) {
                        // collect dotted name parts
                        List<String> parts = new ArrayList<>();
                        Expr cur = ce.callee;
                        while (cur instanceof AttrExpr a) {
                            parts.add(0, a.name);
                            cur = a.object;
                        }
                        if (cur instanceof VarExpr v) parts.add(0, v.name);

                        // attempt to resolve chain in globals
                        Object parent = globals.get(parts.get(0));
                        Object curVal = parent;
                        int resolved = 1;
                        for (int i = 1; i < parts.size() && curVal != null; i++) {
                            if (curVal instanceof Map<?, ?> m) {
                                curVal = ((Map<?, ?>) m).get(parts.get(i));
                                resolved++;
                            } else {
                                curVal = null;
                                break;
                            }
                        }

                        // build positional and keyword args
                        List<Object> posArgs = new ArrayList<>(); Map<String,Object> kwArgs = new LinkedHashMap<>();
                        int pi = 0;
                        for (Arg a : ce.args) {
                            if (a.name == null) posArgs.add(eval(a.expr)); else kwArgs.put(a.name, eval(a.expr));
                        }

                        // fully resolved chain -> call resulting value if callable
                        if (curVal != null && resolved == parts.size()) {
                            if (curVal instanceof FunctionValue fv) return callUserFunction(fv, posArgs, kwArgs);
                            if (curVal instanceof Function) {
                                @SuppressWarnings("unchecked")
                                Function<Object[], Object> fn = (Function<Object[], Object>) curVal;
                                // If there are keyword args, append them as the last positional
                                // argument so Java-backed functions can receive them.
                                Object[] callArr;
                                if (kwArgs != null && !kwArgs.isEmpty()) {
                                    callArr = new Object[posArgs.size() + 1];
                                    for (int i = 0; i < posArgs.size(); i++) callArr[i] = posArgs.get(i);
                                    callArr[posArgs.size()] = kwArgs;
                                } else {
                                    callArr = posArgs.toArray();
                                }
                                return fn.apply(callArr);
                            }
                            // not callable: return the value
                            return curVal;
                        }

                        // Two-part method-call fallback: a.b(x) -> if a exists but has no b, try global b(a,x)
                        if (parts.size() == 2 && parent != null && curVal == null) {
                            Object globalFn = globals.get(parts.get(1));
                            if (globalFn instanceof FunctionValue gfv) {
                                List<Object> p2 = new ArrayList<>(); p2.add(parent); p2.addAll(posArgs);
                                return callUserFunction(gfv, p2, kwArgs);
                            }
                            if (globalFn instanceof Function) {
                                @SuppressWarnings("unchecked")
                                Function<Object[], Object> jgf = (Function<Object[], Object>) globalFn;
                                List<Object> p2 = new ArrayList<>(); p2.add(parent); p2.addAll(posArgs);
                                return jgf.apply(p2.toArray());
                            }
                        }

                        // unresolved chain -> treat as capability invocation (dotted capability name)
                        // Normalize legacy module-style names so scripts using
                        // `draw_2d.components.text` continue to work with the
                        // canonical capability IDs like `draw.2d.text`.
                        java.util.List<String> normParts = new ArrayList<>(parts);
                        if (!normParts.isEmpty()) {
                            String p0 = normParts.get(0);
                            if (p0.startsWith("draw_")) {
                                normParts.set(0, p0.replaceFirst("_", "."));
                            }
                        }
                        if (normParts.size() >= 2 && "components".equals(normParts.get(1))) {
                            normParts.remove(1);
                        }
                        String capName = String.join(".", normParts);
                        Map<String, Object> argMap = new LinkedHashMap<>();
                        int pidx = 0; for (Arg a : ce.args) { if (a.name == null) argMap.put("arg" + (pidx++), eval(a.expr)); else argMap.put(a.name, eval(a.expr)); }
                        Object declared = script.runtimeState().get("declared_capabilities");
                        if (declared instanceof List<?> declList) {
                            boolean ok = false;
                            for (Object o : declList) if (String.valueOf(o).equals(capName)) ok = true;
                            if (!ok) {
                                PjbClientMod.LOGGER.warn("Capability not declared: {} declared={}", capName, declList);
                                return Map.of("status", "fail", "message", "Capability not declared: " + capName, "code", "PERMISSION_DENIED");
                            }
                        }

                        // Log invocation attempt and catch errors from capability handlers
                        PjbClientMod.LOGGER.info("Script invoking capability: {} args={}", capName, argMap);
                        try {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> res = (Map<String, Object>) router.invokeCapability(capName, argMap);
                            // If the capability returned the common {status:ok, result: {...}}
                            // shape, unwrap and return the inner result so assignments like
                            // `text = draw.2d.text(...)` make `text.update(...)` resolve.
                            if (res != null && "ok".equals(res.get("status")) && res.get("result") instanceof Map<?, ?>) {
                                @SuppressWarnings("unchecked")
                                Map<String, Object> inner = (Map<String, Object>) res.get("result");
                                return inner;
                            }
                            return res;
                        } catch (Exception ex) {
                            PjbClientMod.LOGGER.error("Capability invocation failed: {} -> {}", capName, ex.getMessage(), ex);
                            script.runtimeState().put("last_error", errText(ex));
                            return Map.of("status", "fail", "message", "Capability invocation failed: " + (ex.getMessage() == null ? "" : ex.getMessage()), "code", "CAPABILITY_INVOCATION_ERROR");
                        }
                    }

                    // Normal call path
                    Object callee = eval(ce.callee);
                    List<Object> pos = new ArrayList<>(); Map<String,Object> kws = new LinkedHashMap<>();
                    for (Arg a : ce.args) { if (a.name == null) pos.add(eval(a.expr)); else kws.put(a.name, eval(a.expr)); }

                    if (callee instanceof FunctionValue fv) return callUserFunction(fv, pos, kws);
                    if (callee instanceof Function) {
                        @SuppressWarnings("unchecked")
                        Function<Object[], Object> fn = (Function<Object[], Object>) callee;
                        return fn.apply(pos.toArray());
                    }
                    return null;
                }
                if (e instanceof AttrExpr ae) {
                    Object obj = eval(ae.object);
                    if (obj instanceof Map<?,?> m) {
                        // Prefer explicit key if present
                        if (m.containsKey(ae.name)) return m.get(ae.name);

                        // If this looks like a handle proxy (map containing a 'handle' key),
                        // provide live `width`/`height` values computed against the
                        // scaled UI dimensions so GUI-scale changes are reflected.
                        if (m.get("handle") != null && ("width".equals(ae.name) || "height".equals(ae.name))) {
                            try {
                                Object hObj = m.get("handle");
                                String handle = String.valueOf(hObj);
                                var tc = runtime.text2dComponents().get(handle);
                                if (tc != null) {
                                    net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
                                    if (mc != null && mc.textRenderer != null && mc.getWindow() != null) {
                                        var tr = mc.textRenderer;
                                        float scale = (float) (tc.fontSize() / 9.0);
                                        int pixelW = tr.getWidth(tc.text());
                                        int pixelH = tr.fontHeight;
                                        int winW = mc.getWindow().getScaledWidth();
                                        int winH = mc.getWindow().getScaledHeight();
                                        double normW = winW <= 0 ? 0.0 : (pixelW * scale) / (double) winW;
                                        double normH = winH <= 0 ? 0.0 : (pixelH * scale) / (double) winH;
                                        return "width".equals(ae.name) ? normW : normH;
                                    }
                                }
                            } catch (Throwable ignored) {}
                        }
                        return null;
                    }
                    if (obj instanceof FunctionValue fv) return null;
                    // return handle proxy
                    return Map.of("base", obj == null ? "" : obj.toString(), "prop", ae.name);
                }
            } catch (ReturnControl rc) { throw rc; }
            catch (ThrowControl tc) { throw tc; }
            catch (Exception ex) { script.runtimeState().put("last_error", errText(ex)); }
            return null;
        }

        private Object callUserFunction(FunctionValue fv, List<Object> pos, Map<String,Object> kws) {
            // Create an execution frame initialized from the function closure.
            Map<String, Object> frame = new HashMap<>(fv.closure);
            // bind params
            int idx = 0;
            for (Param p : fv.params) {
                Object val = null;
                if (idx < pos.size()) { val = pos.get(idx); idx++; }
                if (kws.containsKey(p.name)) val = kws.get(p.name);
                if (val == null && p.defaultValue != null) val = eval(p.defaultValue);
                frame.put(p.name, val);
            }

            // Snapshot existing global keys so we can persist changes to
            // pre-existing globals while discarding new local-only names.
            Map<String,Object> oldGlobals = new HashMap<>(globals);
            java.util.Set<String> preExistingKeys = new java.util.HashSet<>(globals.keySet());

            try {
                // Merge frame into globals for execution, but do not overwrite
                // existing global keys with stale closure values. This avoids
                // resetting globals that were mutated by previous invocations
                // (e.g. a `frame` counter) while still providing default
                // values from the function closure for names that don't exist
                // yet in the global scope.
                for (Map.Entry<String, Object> en : frame.entrySet()) {
                    globals.putIfAbsent(en.getKey(), en.getValue());
                }
                for (Stmt st : fv.body) execStmt(st);
            } catch (ReturnControl rc) {
                return rc.value;
            } finally {
                // Persist any modifications to previously-existing global names,
                // but drop newly-introduced locals by restoring the snapshot
                for (String k : preExistingKeys) {
                    oldGlobals.put(k, globals.get(k));
                }
                globals.clear(); globals.putAll(oldGlobals);
            }
            return null;
        }

        private boolean isTruthy(Object o) { if (o == null) return false; if (o instanceof Boolean b) return b; if (o instanceof Number n) return n.doubleValue() != 0.0; if (o instanceof String s) return !s.isEmpty(); if (o instanceof List<?> l) return !l.isEmpty(); return true; }

        private String interpFString(String inner) {
            Matcher m = Pattern.compile("\\{([^}]+)\\}").matcher(inner);
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                String exprText = m.group(1).strip();
                Object v = null;
                try {
                    // Parse the expression inside the braces and evaluate it so
                    // function calls and more complex expressions are supported.
                    Lexer lx = new Lexer(exprText + "\n");
                    List<Token> toks = lx.lex();
                    Parser p = new Parser(toks);
                    Program prog = p.parseProgram();
                    if (!prog.body.isEmpty() && prog.body.get(0) instanceof ExprStmt es) {
                        v = eval(((ExprStmt) es).expr);
                    } else {
                        v = globals.get(exprText);
                    }
                } catch (Exception ex) {
                    // Fallback to simple global lookup
                    v = globals.get(exprText);
                }
                m.appendReplacement(sb, Matcher.quoteReplacement(String.valueOf(v == null ? "" : v)));
            }
            m.appendTail(sb);
            return sb.toString();
        }
        private String errText(Object o) {
            if (o == null) return "unknown error";
            if (o instanceof Throwable t) {
                String m = t.getMessage();
                return m != null ? m : t.toString();
            }
            return String.valueOf(o);
        }
    }
}
