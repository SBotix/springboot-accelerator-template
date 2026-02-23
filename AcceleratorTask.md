Create a complete comprehensive plan to create below project, easy to implement phase wise plan. All services should run/deploy to docker micro service, tempo, loki, prometheous, Grafana, postgresql, mongoDB, caching, to mimic real world cluster deployment.

1) Create Sprintboot micro service to expose rest API, one dummy get and post endpoint
    - Global error handling
        - controller advise 
    - complete monitoring and telemetry, using zero code agent of opentelemetry
        - Tempo
        - Loki
        - Promotheus 
        - Grafana
2) Implement postgres DB to get data from DB
    - Implement using Flyway
    - Simple table 2 tables for reference data to store dropdown support for web
    - Enable local caching, what are best option spring defautl caching or caffine. which can be easly migrated to Refis in future with simple config change.
3) For auditing capture each API call using AOP, reflection and anotaions by creating reusable library which multiple microservice can include to capture request body and other request details.
    - Data should be stored in MongoDB