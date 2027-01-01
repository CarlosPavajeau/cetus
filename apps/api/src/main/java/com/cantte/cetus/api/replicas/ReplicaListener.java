package com.cantte.cetus.api.replicas;

import com.cantte.cetus.persistence.ChannelListener;
import io.quarkus.arc.All;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Hears what the other replicas and the worker announce on every {@link ReplicaChannel}, over one direct connection.
 * Each channel bounds on its own what a lost notification costs.
 */
@ApplicationScoped
public class ReplicaListener {

    private static final Logger LOG = Logger.getLogger(ReplicaListener.class);

    @Inject
    @All
    List<ReplicaChannel> channels;

    @ConfigProperty(name = "cetus.access.listen")
    boolean enabled;

    @ConfigProperty(name = "cetus.access.listen-url")
    Optional<String> listenUrl;

    @ConfigProperty(name = "quarkus.datasource.jdbc.url")
    Optional<String> datasourceUrl;

    @ConfigProperty(name = "quarkus.datasource.username")
    Optional<String> username;

    @ConfigProperty(name = "quarkus.datasource.password")
    Optional<String> password;

    private ChannelListener listener;

    void start(@Observes StartupEvent event) {
        Optional<String> url = listenUrl.filter(value -> !value.isBlank()).or(() -> datasourceUrl);
        if (!enabled || url.isEmpty()) {
            LOG.info("Not listening to the other replicas: access changes show within the cache TTL and a request "
                    + "that waits for a document's result answers at its timeout");
            return;
        }
        Map<String, Consumer<String>> consumers =
                channels.stream().collect(Collectors.toMap(ReplicaChannel::channel, channel -> channel::received));
        listener = new ChannelListener(new ChannelListener.Settings(
                "cetus-api-listener",
                url.get(),
                username.orElse(null),
                password.orElse(null),
                () -> channels.forEach(ReplicaChannel::connected),
                consumers));
        listener.start();
    }

    void stop(@Observes ShutdownEvent event) throws InterruptedException {
        if (listener != null) {
            listener.stop();
        }
    }
}
