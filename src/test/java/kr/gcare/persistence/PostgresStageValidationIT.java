package kr.gcare.persistence;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

import java.util.Date;
import java.util.UUID;
import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;
import javax.persistence.metamodel.EntityType;
import kr.gcare.config.PersistenceConfig;
import kr.gcare.persistence.image.ImageDerivative;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;

/**
 * Opt-in check against a real PostgreSQL schema (ICARE-54). Not run by the default build because the
 * class name does not match the surefire default patterns.
 *
 * <pre>
 * set -a; . ./.env; set +a
 * ./mvnw -B -Dtest=PostgresStageValidationIT -Dgcare.it.postgres=true test
 * </pre>
 *
 * Reads POSTGRES_HOST, POSTGRES_PORT, POSTGRES_USER, POSTGRES_PASSWORD and POSTGRES_DB from the
 * environment. Boots the production {@link PersistenceConfig} (hbm2ddl.auto=validate, no schema
 * changes) and runs one smoke transaction that is always rolled back.
 */
public class PostgresStageValidationIT {
    private static LocalContainerEntityManagerFactoryBean factory;
    private static EntityManagerFactory emf;

    @BeforeClass
    public static void boot() throws Exception {
        assumeTrue("set -Dgcare.it.postgres=true to run", Boolean.getBoolean("gcare.it.postgres"));
        String url = "jdbc:postgresql://" + env("POSTGRES_HOST") + ":" + env("POSTGRES_PORT") + "/" + env("POSTGRES_DB");
        DriverManagerDataSource ds = new DriverManagerDataSource(url, env("POSTGRES_USER"), env("POSTGRES_PASSWORD"));
        MockEnvironment environment = new MockEnvironment().withProperty("gcare.jpa.dialect",
            "kr.gcare.persistence.dialect.GcarePostgreSQLDialect");
        factory = new PersistenceConfig().entityManagerFactory(ds, environment);
        factory.afterPropertiesSet(); // fails here when the schema does not match the mappings
        emf = factory.getObject();
    }

    @AfterClass
    public static void shutdown() {
        if (factory != null) factory.destroy();
    }

    @Test
    public void everyEntityIsQueryable() {
        EntityManager em = emf.createEntityManager();
        try {
            em.getTransaction().begin();
            for (EntityType<?> type : emf.getMetamodel().getEntities()) {
                em.createQuery("select count(e) from " + type.getName() + " e", Long.class).getSingleResult();
            }
            em.getTransaction().rollback();
        } finally {
            em.close();
        }
    }

    @Test
    public void byteaAndTimestampRoundTripInRolledBackTransaction() {
        EntityManager em = emf.createEntityManager();
        try {
            em.getTransaction().begin();
            byte[] payload = new byte[300_000];
            new java.util.Random(7).nextBytes(payload);
            ImageDerivative row = new ImageDerivative("SMOKE", UUID.randomUUID().toString(), "smoke", "image/png",
                1, 1, payload.length, "0000000000000000000000000000000000000000000000000000000000000000", payload);
            em.persist(row);
            em.flush();
            em.clear();
            ImageDerivative read = em.find(ImageDerivative.class, row.getDerivativeId());
            assertArrayEquals(payload, read.getContent());
            Date created = (Date) em.createQuery("select d.createdAt from ImageDerivative d where d.derivativeId = :id")
                .setParameter("id", row.getDerivativeId()).getSingleResult();
            assertEquals(true, Math.abs(created.getTime() - System.currentTimeMillis()) < 60_000);
            // Storage convention: timestamp without time zone holds UTC wall-clock time, whatever the
            // server or JVM time zone is.
            String raw = (String) em.createNativeQuery("select to_char(created_at, 'YYYY-MM-DD HH24:MI') "
                + "from gcare_image_derivative where derivative_id = :id").setParameter("id", row.getDerivativeId()).getSingleResult();
            java.text.SimpleDateFormat utc = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm");
            utc.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            assertEquals(utc.format(created), raw);
            em.getTransaction().rollback();
            assertEquals(0L, em.createQuery("select count(d) from ImageDerivative d where d.derivativeId = :id", Long.class)
                .setParameter("id", row.getDerivativeId()).getSingleResult().longValue());
        } finally {
            if (em.getTransaction().isActive()) em.getTransaction().rollback();
            em.close();
        }
    }

    private static String env(String key) {
        String value = System.getenv(key);
        if (value == null || value.isEmpty()) throw new IllegalStateException(key + " is not set");
        return value;
    }
}
