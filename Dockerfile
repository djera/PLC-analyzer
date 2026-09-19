FROM maven:onbuild
CMD ["java", "-jar", "/usr/src/app/target/CLTControl-0.1-jar-with-dependencies.jar"]
