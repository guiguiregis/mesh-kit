package dev.meshline.cloud.agent;

import dev.meshline.cloud.domain.BrokerEntity;
import dev.meshline.cloud.domain.Provider;

import java.util.List;
import java.util.Map;

public final class Regions {
    private static final Map<Provider, List<String>> ALLOWED = Map.of(
            Provider.aws, List.of("ca-central-1", "us-east-1", "eu-west-1"),
            Provider.azure, List.of("canadaeast", "eastus", "westeurope"),
            Provider.gcp, List.of("northamerica-northeast1", "us-central1", "europe-west1"),
            Provider.kubernetes, List.of("ottawa-eks", "montreal-aks", "onprem-ocp")
    );

    private Regions() {
    }

    public static boolean allowed(Provider provider, String region) {
        return ALLOWED.getOrDefault(provider, List.of()).contains(region);
    }

    public static List<String> of(Provider provider) {
        return ALLOWED.getOrDefault(provider, List.of());
    }

    public static String manifest(BrokerEntity broker) {
        if (broker.getProvider() == Provider.kubernetes) {
            return kubernetes(broker);
        }
        return """
                provider: %s
                region: %s
                name: %s
                plan: %s
                note: placement record only. This adapter does not call the cloud API.
                """.formatted(broker.getProvider(), broker.getRegion(), broker.getName(), broker.getPlan());
    }

    private static String kubernetes(BrokerEntity broker) {
        String name = "meshline-" + broker.getName();
        return """
                apiVersion: apps/v1
                kind: Deployment
                metadata:
                  name: %s
                  namespace: meshline
                  labels:
                    app.kubernetes.io/name: meshline-broker
                    meshline.dev/broker: %s
                spec:
                  replicas: 1
                  selector:
                    matchLabels:
                      app.kubernetes.io/name: meshline-broker
                      meshline.dev/broker: %s
                  template:
                    metadata:
                      labels:
                        app.kubernetes.io/name: meshline-broker
                        meshline.dev/broker: %s
                    spec:
                      containers:
                        - name: broker
                          image: meshline/broker:1.0.0
                          ports:
                            - name: messaging
                              containerPort: 55555
                            - name: health
                              containerPort: 8080
                          readinessProbe:
                            httpGet:
                              path: /health
                              port: health
                          resources:
                            requests:
                              cpu: 250m
                              memory: 512Mi
                """.formatted(name, broker.getName(), broker.getName(), broker.getName());
    }
}
