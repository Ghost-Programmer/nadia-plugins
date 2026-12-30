package com.nadia.plugin.network;

import com.nadia.plugin.network.service.DockerComposeDeployService;
import com.nadia.plugin.network.service.DockerComposeDeployService.ComposeContainerStatus;
import com.nadia.plugin.network.service.DockerComposeDeployService.ContainerDeployState;
import com.nadia.plugin.network.service.DockerComposeDeployService.DeploymentResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link DockerComposeDeployService} covering YAML {@code services:} parsing,
 * {@code docker compose ps --format json} parsing, live startup tracking, and error capture.
 */
class DockerComposeDeployServiceTest {

    @Test
    void parsesServicesFromDockerComposeYaml() {
        String yaml = """
                version: '3.8'
                services:
                  # Core database
                  postgres:
                    image: postgres:16-alpine
                    ports:
                      - "5432:5432"
                  "order-api":
                    image: myorg/order-api:latest
                    depends_on:
                      - postgres
                  redis:
                    image: redis:7-alpine
                volumes:
                  pgdata:
                """;
        List<String> services = DockerComposeDeployService.parseComposeServicesFromText(yaml);
        assertEquals(List.of("postgres", "order-api", "redis"), services);
    }

    @Test
    void tracksSuccessfulComposeDeploymentAndPsStatuses(@TempDir Path tempDir) throws Exception {
        Path compose = tempDir.resolve("docker-compose.yml");
        Files.writeString(compose, """
                services:
                  api:
                    image: nginx:alpine
                  db:
                    image: postgres:16-alpine
                """);

        DockerComposeDeployService svc = new DockerComposeDeployService((cmd, dir, timeout, consumer) -> {
            if (cmd.contains("up")) {
                consumer.accept("Container stack-db-1  Starting", true);
                consumer.accept("Container stack-db-1  Started", true);
                consumer.accept("Container stack-api-1  Started", true);
                return 0;
            }
            if (cmd.contains("ps")) {
                consumer.accept("{\"Service\":\"api\",\"Name\":\"stack-api-1\",\"State\":\"running\",\"Status\":\"Up 2 seconds\",\"Health\":\"healthy\"}", false);
                consumer.accept("{\"Service\":\"db\",\"Name\":\"stack-db-1\",\"State\":\"running\",\"Status\":\"Up 3 seconds\",\"Health\":\"\"}", false);
                return 0;
            }
            return 1;
        });

        List<String> errors = new ArrayList<>();
        DeploymentResult res = svc.deployCompose(compose, statuses -> {}, errors::add);

        assertTrue(res.isSuccess());
        assertEquals(0, res.exitCode());
        assertTrue(errors.isEmpty());
        assertEquals(2, res.containers().size());
        assertTrue(res.containers().stream().allMatch(c -> c.state() == ContainerDeployState.RUNNING));
    }

    @Test
    void capturesComposeErrorsAndMarksFailedContainers(@TempDir Path tempDir) throws Exception {
        Path compose = tempDir.resolve("compose.yaml");
        Files.writeString(compose, """
                services:
                  web:
                    image: bad/image:nope
                """);

        DockerComposeDeployService svc = new DockerComposeDeployService((cmd, dir, timeout, consumer) -> {
            if (cmd.contains("up")) {
                consumer.accept("Error response from daemon: pull access denied for bad/image", true);
                return 1;
            }
            return 1;
        });

        List<String> streamedErrors = new ArrayList<>();
        DeploymentResult res = svc.deployCompose(compose, statuses -> {}, streamedErrors::add);

        assertFalse(res.isSuccess());
        assertEquals(1, res.exitCode());
        assertFalse(streamedErrors.isEmpty());
        assertTrue(res.errorText().contains("pull access denied"));
        ComposeContainerStatus web = res.containers().get(0);
        assertEquals("web", web.serviceName());
        assertEquals(ContainerDeployState.ERROR, web.state());
    }
}
