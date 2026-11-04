package io.joshuasalcedo.accounting.application.template;

import io.joshuasalcedo.accounting.application.dto.Industry;
import io.joshuasalcedo.accounting.application.repository.ChartTemplateRepository;
import io.joshuasalcedo.accounting.domain.core.account.AccountType;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Stream;

/**
 * The starter chart templates, read once from a folder of metadata files. Every subfolder is one
 * industry; adding one is adding a folder.
 *
 * <pre>
 * templates/accounts/
 *   index.txt                  the industry folders, one per line (built-in templates only)
 *   common.csv                 accounts every industry with includes-common=yes starts with
 *   retail/                    the folder name is the industry code
 *     industry.properties      name=..., description=..., includes-common=yes|no
 *     accounts.csv             the industry's own accounts
 * </pre>
 *
 * The built-in templates are read through {@code index.txt}, because a folder cannot be listed
 * inside a jar packed into another jar (as Spring Boot packs libraries); a folder on disk is
 * simply listed. Both CSVs have the columns {@code Code, Name, Account type, Detail type}, and may
 * add a fifth, {@code Currency}: an ISO code (e.g. {@code USD}) for an account kept in its own
 * currency, or empty for the books' base currency. The types are display names, e.g.
 * {@code Expenses, Bank charges}. Every row is checked when the
 * templates are read, so a mistake fails at start-up with the file and line, not when a business
 * is set up.
 */
public final class ResourceChartTemplates implements ChartTemplateRepository {

    /** Where the built-in templates are, inside resources. */
    public static final String RESOURCE_FOLDER = "/templates/accounts";
    static final String INDEX_FILE = "index.txt";
    static final String COMMON_FILE = "common.csv";
    static final String INDUSTRY_FILE = "industry.properties";
    static final String ACCOUNTS_FILE = "accounts.csv";

    /** Where the template files come from: the jar's resources, or a folder on disk. */
    private interface Source {
        /** The industry folders, in the order to offer them. */
        List<String> industries();

        /** The file at {@code path} (e.g. "retail/accounts.csv"), if it exists. */
        Optional<String> read(String path);

        /** How to name {@code path} in an error. */
        String where(String path);
    }

    private final Map<String, ChartTemplate> templates = new LinkedHashMap<>();

    /** Reads the built-in templates from resources. */
    public ResourceChartTemplates() {
        this(new Resources());
    }

    /** Reads the templates in {@code folder}, e.g. a copy the user edits outside the jar. */
    public ResourceChartTemplates(Path folder) {
        this(new Folder(folder));
    }

    private ResourceChartTemplates(Source source) {
        List<AccountTemplate> common = source.read(COMMON_FILE)
                .map(text -> readAccounts(text, source.where(COMMON_FILE))).orElse(List.of());
        for (String code : source.industries()) {
            String aboutFile = code + "/" + INDUSTRY_FILE;
            Properties about = readProperties(source.read(aboutFile).orElseThrow(() ->
                    new IllegalStateException(source.where(aboutFile) + " is missing")), source.where(aboutFile));
            Industry industry = new Industry(code, about.getProperty("name", code), about.getProperty("description"));
            boolean includesCommon = yesOrNo(about.getProperty("includes-common", "yes"), source.where(aboutFile));

            List<AccountTemplate> accounts = new ArrayList<>(includesCommon ? common : List.of());
            String accountsFile = code + "/" + ACCOUNTS_FILE;
            source.read(accountsFile).ifPresent(text -> accounts.addAll(readAccounts(text, source.where(accountsFile))));
            try {
                templates.put(code, new ChartTemplate(industry, accounts));
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException(source.where(code) + ": " + e.getMessage(), e);
            }
        }
        if (templates.isEmpty()) {
            throw new IllegalStateException("No industries in " + source.where(""));
        }
    }

    @Override
    public List<Industry> industries() {
        return templates.values().stream().map(ChartTemplate::industry).toList();
    }

    @Override
    public Optional<ChartTemplate> findByIndustry(String industryCode) {
        return Optional.ofNullable(templates.get(industryCode));
    }

    @Override
    public List<ChartTemplate> findAll() {
        return List.copyOf(templates.values());
    }

    // ---- sources

    /** The library's own resources, read one file at a time: works from any jar, nested or not. */
    private static final class Resources implements Source {

        @Override
        public List<String> industries() {
            String index = read(INDEX_FILE).orElseThrow(() ->
                    new IllegalStateException("Missing resource " + RESOURCE_FOLDER + "/" + INDEX_FILE));
            return index.lines().map(String::strip)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .toList();
        }

        @Override
        public Optional<String> read(String path) {
            try (InputStream in = ResourceChartTemplates.class.getResourceAsStream(RESOURCE_FOLDER + "/" + path)) {
                return in == null ? Optional.empty() : Optional.of(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read " + where(path), e);
            }
        }

        @Override
        public String where(String path) {
            return RESOURCE_FOLDER + "/" + path;
        }
    }

    /** A folder on disk: its subfolders with an industry.properties are the industries. */
    private record Folder(Path folder) implements Source {

        @Override
        public List<String> industries() {
            try (Stream<Path> children = Files.list(folder)) {
                return children.filter(Files::isDirectory)
                        .filter(dir -> Files.exists(dir.resolve(INDUSTRY_FILE)))
                        .map(dir -> dir.getFileName().toString())
                        .sorted(Comparator.naturalOrder())
                        .toList();
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot list " + folder, e);
            }
        }

        @Override
        public Optional<String> read(String path) {
            Path file = folder.resolve(path);
            if (!Files.exists(file)) {
                return Optional.empty();
            }
            try {
                return Optional.of(Files.readString(file, StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read " + file, e);
            }
        }

        @Override
        public String where(String path) {
            return folder.resolve(path).toString();
        }
    }

    // ---- reading the files

    private static Properties readProperties(String text, String where) {
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(text));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + where, e);
        }
        return properties;
    }

    private static List<AccountTemplate> readAccounts(String text, String file) {
        List<String> lines = text.lines().toList();
        List<AccountTemplate> accounts = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) { // line 1 is the header
            String line = lines.get(i);
            if (line.isBlank()) {
                continue;
            }
            String where = file + ":" + (i + 1);
            List<String> fields = split(line);
            if (fields.size() != 4 && fields.size() != 5) {
                throw new IllegalStateException(where + ": expected 4 or 5 columns, found " + fields.size());
            }
            try {
                String code = fields.size() == 5 ? fields.get(4).strip() : "";
                DetailType detail = detail(fields.get(2).strip(), fields.get(3).strip());
                accounts.add(code.isEmpty()
                        ? AccountTemplate.of(fields.get(0).strip(), fields.get(1), detail)
                        : AccountTemplate.of(fields.get(0).strip(), fields.get(1), detail, currency(code)));
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException(where + ": " + e.getMessage(), e);
            }
        }
        return accounts;
    }

    private static FiatCurrency currency(String code) {
        return FiatCurrency.findByCode(code)
                .orElseThrow(() -> new IllegalArgumentException("Unknown currency " + code));
    }

    private static DetailType detail(String accountType, String detail) {
        for (AccountType type : AccountType.values()) {
            if (type.displayName().equals(accountType)) {
                return type.details().stream()
                        .filter(d -> d.displayName().equals(detail))
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException(accountType + " has no detail type " + detail));
            }
        }
        throw new IllegalArgumentException("Unknown account type " + accountType);
    }

    private static boolean yesOrNo(String value, String file) {
        return switch (value.strip().toLowerCase(Locale.ROOT)) {
            case "yes" -> true;
            case "no" -> false;
            default -> throw new IllegalStateException(file + ": includes-common must be yes or no, got " + value);
        };
    }

    /** Splits one CSV line; a field in double quotes may hold commas, and "" is a quote. */
    private static List<String> split(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    field.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    field.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                fields.add(field.toString());
                field.setLength(0);
            } else {
                field.append(c);
            }
        }
        fields.add(field.toString());
        return fields;
    }
}
