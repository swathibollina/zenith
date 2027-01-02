# to start a shell
jshell --class-path services/catalog-service/target/classes

# to start a service
mvn -pl services/catalog-service spring-boot:run
mvn -pl services/identity-service spring-boot:run

# to start edge gateway
mvn -pl edge-gateway spring-boot:run

# to connect to DBMS
docker exec -it infra-postgres-1 psql -U postgres

# to connect to app DB
docker exec -it infra-postgres-1 psql -U postgres -d app

# to run identity service in debug mode
make debug s=identity
# then attach the VS code debugger

# to run catalog service in debug mode
make debug s=catalog
# then attach the VS code debugger