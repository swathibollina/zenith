# to start a shell
jshell --class-path services/catalog-service/target/classes

# to start a service
mvn -pl services/catalog-service spring-boot:run
mvn -pl services/identity-service spring-boot:run