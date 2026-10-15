package kr.gcare.support;

import java.io.File;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import javax.persistence.Embeddable;
import javax.persistence.Entity;
import javax.persistence.MappedSuperclass;
import org.hibernate.boot.Metadata;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.tool.hbm2ddl.SchemaExport;
import org.hibernate.tool.schema.TargetType;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;

/**
 * Renders PostgreSQL DDL from the JPA entity metadata without opening a database connection.
 * Test-scope only. Used by the DDL contract test and by the baseline regeneration command
 * documented in docs/persistence.md.
 */
public final class PostgresDdlGenerator {
    public static final String DIALECT = "kr.gcare.persistence.dialect.GcarePostgreSQLDialect";

    private PostgresDdlGenerator() {}

    public static Metadata metadata() throws ClassNotFoundException {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
            .applySetting("hibernate.dialect", DIALECT)
            .applySetting("hibernate.temp.use_jdbc_metadata_defaults", "false")
            .build();
        MetadataSources sources = new MetadataSources(registry);
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));
        scanner.addIncludeFilter(new AnnotationTypeFilter(Embeddable.class));
        scanner.addIncludeFilter(new AnnotationTypeFilter(MappedSuperclass.class));
        for (BeanDefinition bd : scanner.findCandidateComponents("kr.gcare.persistence")) {
            sources.addAnnotatedClass(Class.forName(bd.getBeanClassName()));
        }
        return sources.buildMetadata();
    }

    /** Returns the statements in Hibernate order, each terminated with a semicolon. */
    public static List<String> statements() throws Exception {
        File tmp = File.createTempFile("gcare-ddl", ".sql");
        try {
            SchemaExport export = new SchemaExport();
            export.setOutputFile(tmp.getAbsolutePath());
            export.setFormat(true);
            export.setDelimiter(";");
            export.createOnly(EnumSet.of(TargetType.SCRIPT), metadata());
            String all = new String(java.nio.file.Files.readAllBytes(tmp.toPath()), "UTF-8");
            List<String> out = new ArrayList<>();
            for (String s : all.split(";\\s*\\n")) {
                String t = s.trim();
                if (!t.isEmpty()) out.add(t.endsWith(";") ? t : t + ";");
            }
            return out;
        } finally {
            tmp.delete();
        }
    }

    public static String script() throws Exception {
        StringBuilder sb = new StringBuilder();
        for (String s : statements()) sb.append(s).append("\n\n");
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        System.out.print(script());
    }
}
