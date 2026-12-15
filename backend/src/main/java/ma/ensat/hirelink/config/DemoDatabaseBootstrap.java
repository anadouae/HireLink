package ma.ensat.hirelink.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Remplissage automatique de la base de démonstration au premier démarrage (profil demo) :
 * si la table {@code users} n'existe pas dans {@code hirelink_demo}, crée la base si besoin et
 * charge {@code db/HireLink_base_prefillee.sql} avant l'initialisation de JPA (ddl-auto=validate).
 * Ne s'exécute que pour le profil demo et uniquement sur la base {@code hirelink_demo} ;
 * une base déjà présente n'est jamais rechargée, la base officielle {@code hirelink} n'est jamais visée.
 */
@Component
public class DemoDatabaseBootstrap implements BeanFactoryPostProcessor, EnvironmentAware {

    private static final Logger log = LoggerFactory.getLogger(DemoDatabaseBootstrap.class);
    static final String DEMO_DATABASE = "hirelink_demo";
    static final String SEED_SCRIPT = "db/HireLink_base_prefillee.sql";

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
        if (!environment.getProperty("hirelink.demo.auto-init", Boolean.class, false)) return;
        if (!environment.acceptsProfiles(Profiles.of("demo"))) return;

        String url = environment.getProperty("spring.datasource.url", "");
        String authority;
        try {
            URI uri = URI.create(url.substring("jdbc:".length()));
            String path = uri.getPath() == null ? "" : uri.getPath();
            if (uri.getRawAuthority() == null || !("/" + DEMO_DATABASE).equalsIgnoreCase(path)) {
                log.warn("Remplissage automatique ignoré : la base cible n'est pas {}.", DEMO_DATABASE);
                return;
            }
            authority = uri.getRawAuthority();
        } catch (RuntimeException e) {
            log.warn("Remplissage automatique ignoré : URL JDBC illisible.");
            return;
        }

        String user = environment.getProperty("spring.datasource.username", "");
        String password = environment.getProperty("spring.datasource.password", "");
        int q = url.indexOf('?');
        String params = q < 0 ? "" : url.substring(q);
        String serverUrl = "jdbc:mysql://" + authority + "/" + params;
        String targetUrl = "jdbc:mysql://" + authority + "/" + DEMO_DATABASE + params;

        try {
            try (Connection server = DriverManager.getConnection(serverUrl, user, password);
                 Statement st = server.createStatement()) {
                st.executeUpdate("CREATE DATABASE IF NOT EXISTS `" + DEMO_DATABASE
                        + "` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
            }
            try (Connection c = DriverManager.getConnection(targetUrl, user, password)) {
                if (tableExists(c, "users")) {
                    log.info("Base de démonstration {} déjà présente — rien à recharger.", DEMO_DATABASE);
                    return;
                }
                log.info("Base de démonstration absente : création des tables et chargement de {}...", SEED_SCRIPT);
                long start = System.currentTimeMillis();
                try (Statement st = c.createStatement()) {
                    st.execute("SET NAMES utf8mb4");
                    st.execute("SET time_zone = '+00:00'");
                    st.execute("SET FOREIGN_KEY_CHECKS = 0");
                    st.execute("SET UNIQUE_CHECKS = 0");
                    st.execute("SET SQL_MODE = 'NO_AUTO_VALUE_ON_ZERO'");
                }
                ScriptUtils.executeSqlScript(c, new EncodedResource(
                        new ByteArrayResource(readSeedScript()), StandardCharsets.UTF_8));
                try (Statement st = c.createStatement()) {
                    st.execute("SET FOREIGN_KEY_CHECKS = 1");
                    st.execute("SET UNIQUE_CHECKS = 1");
                }
                long seconds = Math.max(1, (System.currentTimeMillis() - start) / 1000);
                log.info("Base de démonstration {} créée et remplie en {} s : {} comptes, {} offres, {} candidatures.",
                        DEMO_DATABASE, seconds, count(c, "users"), count(c, "job_offers"), count(c, "applications"));
            }
        } catch (SQLException | IOException e) {
            throw new IllegalStateException("Initialisation automatique de la base de démonstration impossible : "
                    + e.getMessage(), e);
        }
    }

    private static boolean tableExists(Connection c, String table) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = ?")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    private static long count(Connection c, String table) throws SQLException {
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM `" + table + "`")) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private static byte[] readSeedScript() throws IOException {
        ClassPathResource resource = new ClassPathResource(SEED_SCRIPT);
        try (InputStream in = resource.getInputStream()) {
            String script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            StringBuilder kept = new StringBuilder(script.length());
            for (String line : script.split("\\R")) {
                // Les commentaires conditionnels /*!40101 ... */ du dump ne portent que des
                // réglages de session, déjà posés sur la connexion ci-dessus.
                if (line.stripLeading().startsWith("/*!")) continue;
                kept.append(line).append('\n');
            }
            return kept.toString().getBytes(StandardCharsets.UTF_8);
        }
    }
}
