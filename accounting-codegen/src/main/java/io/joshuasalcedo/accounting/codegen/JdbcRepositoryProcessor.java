package io.joshuasalcedo.accounting.codegen;

import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.tools.Diagnostic;
import javax.tools.StandardLocation;
import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Writes a JDBC repository for each {@link JdbcRepository}: the class implementing its port, and its table's DDL in
 * {@code db/generated-schema.sql}, with {@code GeneratedTables} listing the tables. The code it writes uses the
 * repository's own package's {@code Jdbc}, {@code Versioned} and {@code Json} (in {@code accounting-persistence}).
 */
@SupportedAnnotationTypes("io.joshuasalcedo.accounting.codegen.JdbcRepository")
public final class JdbcRepositoryProcessor extends AbstractProcessor {

    private static final String ANNOTATION = "io.joshuasalcedo.accounting.codegen.JdbcRepository";

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latestSupported();
    }

    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment round) {
        List<String> tables = new ArrayList<>();
        StringBuilder ddl = new StringBuilder("-- Written by accounting-codegen from the @JdbcRepository declarations. Do not edit.\n"
                                              + "-- Standard SQL for PostgreSQL that also runs on H2; safe to run again.\n");
        String pkg = null;
        for (Element element : round.getElementsAnnotatedWith(processingEnv.getElementUtils().getTypeElement(ANNOTATION))) {
            try {
                Spec spec = spec((TypeElement) element);
                pkg = spec.pkg;
                new Generator(spec).write();
                tables.add(spec.table);
                ddl.append('\n').append(spec.ddl());
            } catch (Refused refused) {
                processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, refused.getMessage(), element);
            } catch (IOException e) {
                processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, "Could not write: " + e.getMessage(), element);
            }
        }
        if (pkg != null) {
            try {
                writeTables(pkg, tables);
                try (Writer w = processingEnv.getFiler().createResource(StandardLocation.CLASS_OUTPUT, "", "db/generated-schema.sql").openWriter()) {
                    w.write(ddl.toString());
                }
            } catch (IOException e) {
                processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, "Could not write the generated schema: " + e.getMessage());
            }
        }
        return true;
    }

    private void writeTables(String pkg, List<String> tables) throws IOException {
        StringBuilder s = new StringBuilder();
        s.append("package ").append(pkg).append(";\n\n");
        s.append("/** The tables of the generated repositories. Written by accounting-codegen; do not edit. */\n");
        s.append("final class GeneratedTables {\n\n");
        s.append("    static final java.util.List<String> NAMES = java.util.List.of(");
        for (int i = 0; i < tables.size(); i++) {
            s.append(i == 0 ? "" : ", ").append('"').append(tables.get(i)).append('"');
        }
        s.append(");\n\n    /** Their CREATE TABLE statements. */\n    static final String SCHEMA = \"/db/generated-schema.sql\";\n\n");
        s.append("    private GeneratedTables() {\n    }\n}\n");
        try (Writer w = processingEnv.getFiler().createSourceFile(pkg + ".GeneratedTables").openWriter()) {
            w.write(s.toString());
        }
    }

    // =============================================================================================== the declaration

    /** A refusal of a declaration, said at it. */
    private static final class Refused extends RuntimeException {
        Refused(String message) {
            super(message);
        }
    }

    enum Leaf {
        UUID("VARCHAR(36)", "java.sql.Types.VARCHAR"), STRING("VARCHAR(400)", "java.sql.Types.VARCHAR"),
        ENUM("VARCHAR(60)", "java.sql.Types.VARCHAR"), DECIMAL("DECIMAL(38,18)", "java.sql.Types.DECIMAL"),
        DATE("DATE", "java.sql.Types.DATE"), INSTANT("TIMESTAMP", "java.sql.Types.TIMESTAMP"), INT("INTEGER", "java.sql.Types.INTEGER"),
        LONG("BIGINT", "java.sql.Types.BIGINT"), BOOLEAN("BOOLEAN", "java.sql.Types.BOOLEAN");

        final String sql;
        final String sqlType;

        Leaf(String sql, String sqlType) {
            this.sql = sql;
            this.sqlType = sqlType;
        }
    }

    /** A column: its name, the snapshot components that lead to it, the type of the first one, and what it is. */
    record ColumnSpec(String name, List<String> path, TypeMirror rootType, Leaf leaf, boolean indexed) {
    }

    record FinderSpec(String method, List<String> columns, String orderBy, boolean ignoreCase) {
    }

    final class Spec {
        TypeElement declaration;
        String pkg;
        String table;
        TypeElement port;
        DeclaredType portType;
        TypeElement aggregate;
        TypeElement snapshot;
        String className;
        boolean versioned;
        final Map<String, ColumnSpec> columns = new LinkedHashMap<>();
        final Map<String, FinderSpec> finders = new LinkedHashMap<>();

        String ddl() {
            StringBuilder s = new StringBuilder("CREATE TABLE IF NOT EXISTS " + table + " (\n");
            for (ColumnSpec c : columns.values()) {
                s.append("    ").append(pad(c.name)).append(c.leaf.sql);
                s.append(c.name.equals("id") ? " NOT NULL PRIMARY KEY" : "").append(",\n");
            }
            if (versioned) {
                s.append("    ").append(pad("version")).append("BIGINT NOT NULL,\n");
            }
            s.append("    ").append(pad("body")).append("TEXT NOT NULL\n);\n");
            for (ColumnSpec c : columns.values()) {
                if (c.indexed && !c.name.equals("id")) {
                    s.append("CREATE INDEX IF NOT EXISTS ").append(table).append('_').append(c.name).append(" ON ").append(table)
                            .append(" (").append(c.name).append(");\n");
                }
            }
            return s.toString();
        }
    }

    private static String pad(String name) {
        return name.length() >= 16 ? name + " " : name + " ".repeat(16 - name.length());
    }

    private Spec spec(TypeElement declaration) {
        AnnotationMirror mirror = declaration.getAnnotationMirrors().stream()
                .filter(m -> ((TypeElement) m.getAnnotationType().asElement()).getQualifiedName().contentEquals(ANNOTATION))
                .findFirst().orElseThrow();
        Map<String, AnnotationValue> values = values(mirror);
        Spec spec = new Spec();
        spec.declaration = declaration;
        spec.pkg = packageOf(declaration);
        spec.table = (String) values.get("table").getValue();
        if (!spec.table.matches("[a-z][a-z0-9_]{0,62}")) {
            throw new Refused("A table name is lower-case letters, digits and _: " + spec.table);
        }
        spec.port = element((TypeMirror) values.get("port").getValue());
        spec.portType = (DeclaredType) spec.port.asType();
        spec.aggregate = element((TypeMirror) values.get("aggregate").getValue());
        spec.snapshot = element((TypeMirror) values.get("snapshot").getValue());
        if (spec.snapshot.getKind() != ElementKind.RECORD) {
            throw new Refused(spec.snapshot + " is not a record");
        }
        spec.className = "Jdbc" + spec.port.getSimpleName();
        checkAggregate(spec);

        Map<String, TypeMirror> components = components(spec.snapshot);
        if (!components.containsKey("id")) {
            throw new Refused(spec.snapshot + " has no id");
        }
        spec.versioned = components.containsKey("version")
                         && components.get("version").getKind() == TypeKind.LONG;
        spec.columns.put("id", column(spec, "id", "id", false));
        if (components.containsKey("chartId")) {
            spec.columns.put("chart_id", column(spec, "chart_id", "chartId", true));
        }
        for (AnnotationValue v : list(values.get("columns"))) {
            Map<String, AnnotationValue> c = values((AnnotationMirror) v.getValue());
            String name = (String) c.get("name").getValue();
            if (!name.matches("[a-z][a-z0-9_]{0,62}") || name.equals("version") || name.equals("body")) {
                throw new Refused("Not a column name of its own: " + name);
            }
            spec.columns.put(name, column(spec, name, (String) c.get("path").getValue(), true));
        }
        for (AnnotationValue v : list(values.get("finders"))) {
            Map<String, AnnotationValue> f = values((AnnotationMirror) v.getValue());
            List<String> cols = list(f.get("columns")).stream().map(x -> (String) x.getValue()).toList();
            for (String col : cols) {
                if (!spec.columns.containsKey(col)) {
                    throw new Refused("A finder looks up by a column " + spec.table + " does not have: " + col);
                }
            }
            String method = (String) f.get("method").getValue();
            spec.finders.put(method, new FinderSpec(method, cols, (String) f.get("orderBy").getValue(),
                                                    (Boolean) f.get("ignoreCase").getValue()));
        }
        return spec;
    }

    private void checkAggregate(Spec spec) {
        boolean snapshot = false;
        boolean restore = false;
        for (Element e : processingEnv.getElementUtils().getAllMembers(spec.aggregate)) {
            if (e instanceof ExecutableElement m && m.getModifiers().contains(Modifier.PUBLIC)) {
                if (m.getSimpleName().contentEquals("snapshot") && m.getParameters().isEmpty() && !m.getModifiers().contains(Modifier.STATIC)
                    && processingEnv.getTypeUtils().isSameType(m.getReturnType(), spec.snapshot.asType())) {
                    snapshot = true;
                }
                if (m.getSimpleName().contentEquals("restore") && m.getModifiers().contains(Modifier.STATIC) && m.getParameters().size() == 1
                    && processingEnv.getTypeUtils().isSameType(m.getParameters().getFirst().asType(), spec.snapshot.asType())) {
                    restore = true;
                }
            }
        }
        if (!snapshot || !restore) {
            throw new Refused(spec.aggregate + " needs a public snapshot() giving " + spec.snapshot.getSimpleName()
                              + " and a public static restore(" + spec.snapshot.getSimpleName() + ")");
        }
    }

    private ColumnSpec column(Spec spec, String name, String path, boolean indexed) {
        List<String> segments = new ArrayList<>(List.of(path.split("\\.")));
        TypeMirror type = spec.snapshot.asType();
        TypeMirror rootType = null;
        for (int i = 0; i < segments.size(); i++) {
            TypeElement record = element(type);
            if (record == null || record.getKind() != ElementKind.RECORD) {
                throw new Refused("Column " + name + ": " + segments.get(i) + " is not inside a record");
            }
            type = components(record).get(segments.get(i));
            if (type == null) {
                throw new Refused("Column " + name + ": " + record.getSimpleName() + " has no " + segments.get(i));
            }
            if (i == 0) {
                rootType = type;
            }
        }
        // a record of one component (an id) is its one value
        while (leaf(type) == null && element(type) != null && element(type).getKind() == ElementKind.RECORD
               && components(element(type)).size() == 1) {
            Map.Entry<String, TypeMirror> only = components(element(type)).entrySet().iterator().next();
            segments.add(only.getKey());
            type = only.getValue();
        }
        Leaf leaf = leaf(type);
        if (leaf == null) {
            throw new Refused("Column " + name + " (" + path + ") is a " + type + ", not a plain value");
        }
        return new ColumnSpec(name, segments, rootType, leaf, indexed);
    }

    // =============================================================================================== writing a repository

    private final class Generator {
        final Spec spec;
        final StringBuilder out = new StringBuilder();
        final Map<String, TypeMirror> codecs = new LinkedHashMap<>();   // method suffix -> type, records and sealed interfaces
        final Set<String> written = new LinkedHashSet<>();
        final String snapshotName;
        final String aggregateName;

        Generator(Spec spec) {
            this.spec = spec;
            this.snapshotName = spec.snapshot.getQualifiedName().toString();
            this.aggregateName = spec.aggregate.getQualifiedName().toString();
        }

        void write() throws IOException {
            String cols = String.join(", ", spec.columns.keySet());
            List<String> insertCols = new ArrayList<>(spec.columns.keySet());
            insertCols.add("body");
            List<String> updateCols = new ArrayList<>(spec.columns.keySet());
            updateCols.remove("id");
            updateCols.add("body");

            line("package " + spec.pkg + ";");
            line("");
            line("/**");
            line(" * " + spec.port.getSimpleName() + " on JDBC, in the table {@code " + spec.table + "}: written by accounting-codegen from");
            line(" * {@link " + spec.declaration.getQualifiedName() + "}. Do not edit.");
            line(" */");
            line("public final class " + spec.className + " implements " + spec.port.getQualifiedName() + " {");
            line("");
            line("    private static final String SELECT = \"SELECT body" + (spec.versioned ? ", version" : "") + " FROM " + spec.table + "\";");
            line("    private final Jdbc jdbc;");
            line("");
            line("    public " + spec.className + "(Jdbc jdbc) {");
            line("        this.jdbc = java.util.Objects.requireNonNull(jdbc, \"jdbc\");");
            line("    }");
            line("");

            // ---- save
            line("    @Override");
            line("    public void save(" + aggregateName + " thing) {");
            line("        " + snapshotName + " s = thing.snapshot();");
            line("        String body = Json.write(" + encodeCall(spec.snapshot.asType(), "s") + ");");
            line("        Object[] insert = {" + String.join(", ", insertCols.stream().map(c -> c.equals("body") ? "body" : columnOfSnapshot(c)).toList()) + "};");
            line("        Object[] update = {" + String.join(", ", updateCols.stream().map(c -> c.equals("body") ? "body" : columnOfSnapshot(c)).toList()) + "};");
            String insertSql = "INSERT INTO " + spec.table + " (" + String.join(", ", insertCols) + (spec.versioned ? ", version" : "")
                               + ") VALUES (" + "?, ".repeat(insertCols.size() - 1) + "?" + (spec.versioned ? ", ?" : "") + ")";
            String set = String.join(", ", updateCols.stream().map(c -> c + " = ?").toList());
            line("        jdbc.write(connection -> {");
            if (spec.versioned) {
                line("            Versioned.save(connection, \"" + spec.table + "\", String.valueOf(" + columnOfSnapshot("id") + "), s.version(),");
                line("                    \"" + insertSql + "\", insert,");
                line("                    \"UPDATE " + spec.table + " SET " + set + ", version = ? WHERE id = ? AND version = ?\", update);");
            } else {
                line("            if (Jdbc.update(connection, \"UPDATE " + spec.table + " SET " + set + " WHERE id = ?\", append(update, "
                     + columnOfSnapshot("id") + ")) == 0) {");
                line("                Jdbc.update(connection, \"" + insertSql + "\", insert);");
                line("            }");
            }
            line("            return null;");
            line("        });");
            line("    }");
            line("");

            // ---- the port's look-ups
            Map<String, ExecutableElement> methods = new LinkedHashMap<>();
            for (Element e : processingEnv.getElementUtils().getAllMembers(spec.port)) {
                if (e instanceof ExecutableElement m && m.getModifiers().contains(Modifier.ABSTRACT)) {
                    methods.put(m.getSimpleName().toString(), m);
                }
            }
            for (ExecutableElement m : methods.values()) {
                String name = m.getSimpleName().toString();
                ExecutableType resolved = (ExecutableType) processingEnv.getTypeUtils().asMemberOf(spec.portType, m);
                if (name.equals("save")) {
                    continue;
                }
                FinderSpec finder = name.equals("findById") ? new FinderSpec("findById", List.of("id"), "", false) : spec.finders.get(name);
                if (finder == null) {
                    throw new Refused(spec.port.getSimpleName() + "." + name + " needs a @Finder");
                }
                finder(resolved, finder);
            }

            // ---- reading a row
            line("    private static " + aggregateName + " row(java.sql.ResultSet row) throws java.sql.SQLException {");
            line("        java.util.Map<?, ?> m = (java.util.Map<?, ?>) Json.parse(row.getString(\"body\"));");
            line("        " + snapshotName + " s = " + decodeSnapshot() + ";");
            line("        return " + aggregateName + ".restore(s);");
            line("    }");
            line("");

            // ---- columns
            for (ColumnSpec c : spec.columns.values()) {
                columnMethod(c);
            }

            line("    private static Object[] append(Object[] params, Object... more) {");
            line("        Object[] all = java.util.Arrays.copyOf(params, params.length + more.length);");
            line("        System.arraycopy(more, 0, all, params.length, more.length);");
            line("        return all;");
            line("    }");
            line("");

            // ---- the snapshot as JSON
            while (written.size() < codecs.size()) {
                for (Map.Entry<String, TypeMirror> codec : new ArrayList<>(codecs.entrySet())) {
                    if (written.add(codec.getKey())) {
                        codec(codec.getKey(), codec.getValue());
                    }
                }
            }
            line("}");
            try (Writer w = processingEnv.getFiler().createSourceFile(spec.pkg + "." + spec.className, spec.declaration).openWriter()) {
                w.write(out.toString());
            }
        }

        void finder(ExecutableType resolved, FinderSpec finder) {
            List<? extends TypeMirror> params = resolved.getParameterTypes();
            if (params.size() != finder.columns.size()) {
                throw new Refused(finder.method + " has " + params.size() + " parameters for " + finder.columns.size() + " columns");
            }
            TypeMirror returns = resolved.getReturnType();
            TypeElement returned = element(returns);
            boolean list = returned != null && returned.getQualifiedName().contentEquals("java.util.List");
            boolean optional = returned != null && returned.getQualifiedName().contentEquals("java.util.Optional");
            if (!list && !optional) {
                throw new Refused(finder.method + " returns a " + returns + ": a List or an Optional");
            }
            StringBuilder where = new StringBuilder();
            List<String> args = new ArrayList<>();
            StringBuilder signature = new StringBuilder();
            for (int i = 0; i < params.size(); i++) {
                ColumnSpec c = spec.columns.get(finder.columns.get(i));
                TypeMirror param = params.get(i);
                signature.append(i == 0 ? "" : ", ").append(param).append(" p").append(i);
                where.append(i == 0 ? " WHERE " : " AND ");
                boolean text = finder.ignoreCase && c.leaf == Leaf.STRING;
                where.append(text ? "LOWER(" + c.name + ") = LOWER(?)" : c.name + " = ?");
                if (processingEnv.getTypeUtils().isSameType(processingEnv.getTypeUtils().erasure(param),
                                                             processingEnv.getTypeUtils().erasure(c.rootType))) {
                    args.add(c.name + "Of(p" + i + ")");
                } else if (leaf(param) == c.leaf && c.path.size() == 1) {
                    args.add("p" + i);
                } else {
                    throw new Refused(finder.method + ": parameter " + (i + 1) + " is a " + param + ", but " + c.name + " is a " + c.rootType);
                }
            }
            String order = finder.orderBy.isBlank() ? "id" : finder.orderBy;
            line("    @Override");
            line("    public " + returns + " " + finder.method + "(" + signature + ") {");
            line("        java.util.List<" + aggregateName + "> found = jdbc.read(connection -> Jdbc.query(connection,");
            line("                SELECT + \"" + where + " ORDER BY " + order + "\", " + spec.className + "::row" + (args.isEmpty() ? "" : ", " + String.join(", ", args)) + "));");
            line(list ? "        return found;" : "        return found.stream().findFirst();");
            line("    }");
            line("");
        }

        /** {@code <column>Of(<first component>)}: the column's value from the snapshot's component it starts at. */
        void columnMethod(ColumnSpec c) {
            line("    private static Object " + c.name + "Of(" + c.rootType + " v0) {");
            String current = "v0";
            for (int i = 1; i < c.path.size(); i++) {
                line("        if (" + current + " == null) {");
                line("            return new Jdbc.Null(" + c.leaf.sqlType + ");");
                line("        }");
                line("        var v" + i + " = " + current + "." + c.path.get(i) + "();");
                current = "v" + i;
            }
            if (c.rootType.getKind().isPrimitive() && c.path.size() == 1) {
                line("        return " + current + ";");
            } else {
                line("        return " + current + " == null ? new Jdbc.Null(" + c.leaf.sqlType + ") : " + current + ";");
            }
            line("    }");
            line("");
        }

        String columnOfSnapshot(String column) {
            ColumnSpec c = spec.columns.get(column);
            return c.name + "Of(s." + c.path.getFirst() + "())";
        }

        /** The snapshot from the row's JSON ({@code m}), one component a line; its version from the row's column. */
        String decodeSnapshot() {
            Map<String, TypeMirror> components = components(spec.snapshot);
            List<String> args = new ArrayList<>();
            for (Map.Entry<String, TypeMirror> c : components.entrySet()) {
                args.add(spec.versioned && c.getKey().equals("version") ? "row.getLong(\"version\")"
                        : decodeCall(c.getValue(), "m.get(\"" + c.getKey() + "\")"));
            }
            return "new " + snapshotName + "(\n                " + String.join(",\n                ", args) + ")";
        }

        // ---- JSON: a tree of maps, lists, text, numbers and booleans (see Json)

        String encodeCall(TypeMirror type, String value) {
            Leaf leaf = leaf(type);
            if (leaf != null) {
                return "Json.of(" + value + ")";
            }
            TypeElement e = element(type);
            if (e == null) {
                throw new Refused("Cannot keep a " + type);
            }
            String qn = e.getQualifiedName().toString();
            if (qn.equals("java.util.List") || qn.equals("java.util.Set")) {
                TypeMirror item = ((DeclaredType) type).getTypeArguments().getFirst();
                String x = "v" + value.length();
                return "Json.list(" + value + ", " + x + " -> " + encodeCall(item, x) + ")";
            }
            if (qn.equals("java.util.Map")) {
                List<? extends TypeMirror> args = ((DeclaredType) type).getTypeArguments();
                if (leaf(args.get(0)) != Leaf.STRING) {
                    throw new Refused("A map is kept by text keys, not " + args.get(0));
                }
                String x = "v" + value.length();
                return "Json.map(" + value + ", " + x + " -> " + encodeCall(args.get(1), x) + ")";
            }
            return "encode_" + codecFor(type) + "(" + value + ")";
        }

        String decodeCall(TypeMirror type, String value) {
            Leaf leaf = leaf(type);
            if (leaf != null) {
                return switch (leaf) {
                    case UUID -> "Json.uuid(" + value + ")";
                    case STRING -> "Json.text(" + value + ")";
                    case ENUM -> "Json.enumValue(" + processingEnv.getTypeUtils().erasure(type) + ".class, " + value + ")";
                    case DECIMAL -> "Json.decimal(" + value + ")";
                    case DATE -> "Json.date(" + value + ")";
                    case INSTANT -> "Json.instant(" + value + ")";
                    case INT -> type.getKind().isPrimitive() ? "Json.intValue(" + value + ")" : "Json.boxedInt(" + value + ")";
                    case LONG -> type.getKind().isPrimitive() ? "Json.longValue(" + value + ")" : "Json.boxedLong(" + value + ")";
                    case BOOLEAN -> type.getKind().isPrimitive() ? "Json.booleanValue(" + value + ")" : "Json.boxedBoolean(" + value + ")";
                };
            }
            TypeElement e = element(type);
            String qn = e.getQualifiedName().toString();
            if (qn.equals("java.util.List") || qn.equals("java.util.Set")) {
                TypeMirror item = ((DeclaredType) type).getTypeArguments().getFirst();
                String x = "item" + value.length();
                return "Json." + (qn.endsWith("List") ? "toList" : "toSet") + "(" + value + ", " + x + " -> " + decodeCall(item, x) + ")";
            }
            if (qn.equals("java.util.Map")) {
                TypeMirror v = ((DeclaredType) type).getTypeArguments().get(1);
                String x = "item" + value.length();
                return "Json.toMap(" + value + ", " + x + " -> " + decodeCall(v, x) + ")";
            }
            return "decode_" + codecFor(type) + "(" + value + ")";
        }

        String codecFor(TypeMirror type) {
            TypeElement e = element(type);
            boolean record = e.getKind() == ElementKind.RECORD;
            boolean sealed = e.getKind() == ElementKind.INTERFACE && e.getModifiers().contains(Modifier.SEALED);
            if (!record && !sealed) {
                throw new Refused("Cannot keep a " + type + ": only records, enums, sealed interfaces of records, collections and plain values");
            }
            String suffix = e.getQualifiedName().toString().replaceAll("[^A-Za-z0-9]", "_");
            codecs.putIfAbsent(suffix, processingEnv.getTypeUtils().erasure(type));
            return suffix;
        }

        void codec(String suffix, TypeMirror type) {
            TypeElement e = element(type);
            String name = e.getQualifiedName().toString();
            if (e.getKind() == ElementKind.RECORD) {
                Map<String, TypeMirror> components = components(e);
                line("    private static Object encode_" + suffix + "(" + name + " v) {");
                line("        if (v == null) {");
                line("            return null;");
                line("        }");
                line("        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();");
                for (Map.Entry<String, TypeMirror> c : components.entrySet()) {
                    line("        m.put(\"" + c.getKey() + "\", " + encodeCall(c.getValue(), "v." + c.getKey() + "()") + ");");
                }
                line("        return m;");
                line("    }");
                line("");
                line("    private static " + name + " decode_" + suffix + "(Object o) {");
                line("        if (o == null) {");
                line("            return null;");
                line("        }");
                line("        java.util.Map<?, ?> m = (java.util.Map<?, ?>) o;");
                List<String> args = new ArrayList<>();
                for (Map.Entry<String, TypeMirror> c : components.entrySet()) {
                    args.add(decodeCall(c.getValue(), "m.get(\"" + c.getKey() + "\")"));
                }
                line("        return new " + name + "(" + String.join(", ", args) + ");");
                line("    }");
                line("");
            } else {
                List<? extends TypeMirror> permitted = e.getPermittedSubclasses();
                line("    private static Object encode_" + suffix + "(" + name + " v) {");
                line("        if (v == null) {");
                line("            return null;");
                line("        }");
                for (TypeMirror p : permitted) {
                    TypeElement pe = element(p);
                    if (pe.getKind() != ElementKind.RECORD) {
                        throw new Refused(name + " allows " + pe + ", which is not a record");
                    }
                    String ps = codecFor(p);
                    line("        if (v instanceof " + pe.getQualifiedName() + " x) {");
                    line("            @SuppressWarnings(\"unchecked\") java.util.Map<String, Object> m = (java.util.Map<String, Object>) encode_" + ps + "(x);");
                    line("            m.put(\"@type\", \"" + pe.getSimpleName() + "\");");
                    line("            return m;");
                    line("        }");
                }
                line("        throw new IllegalArgumentException(\"Cannot keep a \" + v.getClass());");
                line("    }");
                line("");
                line("    private static " + name + " decode_" + suffix + "(Object o) {");
                line("        if (o == null) {");
                line("            return null;");
                line("        }");
                line("        Object type = ((java.util.Map<?, ?>) o).get(\"@type\");");
                for (TypeMirror p : permitted) {
                    TypeElement pe = element(p);
                    line("        if (\"" + pe.getSimpleName() + "\".equals(type)) {");
                    line("            return decode_" + codecFor(p) + "(o);");
                    line("        }");
                }
                line("        throw new IllegalArgumentException(\"Not a kind of " + e.getSimpleName() + ": \" + type);");
                line("    }");
                line("");
            }
        }

        void line(String s) {
            out.append(s).append('\n');
        }
    }

    // =============================================================================================== the types

    private Leaf leaf(TypeMirror type) {
        switch (type.getKind()) {
            case INT -> {
                return Leaf.INT;
            }
            case LONG -> {
                return Leaf.LONG;
            }
            case BOOLEAN -> {
                return Leaf.BOOLEAN;
            }
            default -> {
            }
        }
        TypeElement e = element(type);
        if (e == null) {
            return null;
        }
        if (e.getKind() == ElementKind.ENUM) {
            return Leaf.ENUM;
        }
        return switch (e.getQualifiedName().toString()) {
            case "java.util.UUID" -> Leaf.UUID;
            case "java.lang.String" -> Leaf.STRING;
            case "java.math.BigDecimal" -> Leaf.DECIMAL;
            case "java.time.LocalDate" -> Leaf.DATE;
            case "java.time.Instant" -> Leaf.INSTANT;
            case "java.lang.Integer" -> Leaf.INT;
            case "java.lang.Long" -> Leaf.LONG;
            case "java.lang.Boolean" -> Leaf.BOOLEAN;
            default -> null;
        };
    }

    private Map<String, TypeMirror> components(TypeElement record) {
        Map<String, TypeMirror> components = new LinkedHashMap<>();
        for (RecordComponentElement c : record.getRecordComponents()) {
            components.put(c.getSimpleName().toString(), c.asType());
        }
        return components;
    }

    private TypeElement element(TypeMirror type) {
        return type instanceof DeclaredType d && d.asElement() instanceof TypeElement t ? t : null;
    }

    private String packageOf(Element e) {
        Element p = e;
        while (!(p instanceof PackageElement)) {
            p = p.getEnclosingElement();
        }
        return ((PackageElement) p).getQualifiedName().toString();
    }

    private Map<String, AnnotationValue> values(AnnotationMirror mirror) {
        Map<String, AnnotationValue> values = new LinkedHashMap<>();
        processingEnv.getElementUtils().getElementValuesWithDefaults(mirror)
                .forEach((k, v) -> values.put(k.getSimpleName().toString(), v));
        return values;
    }

    @SuppressWarnings("unchecked")
    private static List<AnnotationValue> list(AnnotationValue value) {
        return value == null ? List.of() : (List<AnnotationValue>) value.getValue();
    }
}
