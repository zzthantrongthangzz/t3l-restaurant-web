package t3l.restaurant.t3l_restaurant;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:local_integration;MODE=MySQL",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.defer-datasource-initialization=true",
    "spring.sql.init.mode=embedded",
    "spring.sql.init.data-locations=classpath:reservation-test-tables.sql",
    "spring.data.mongodb.uri=mongodb://127.0.0.1:27099/local_integration?serverSelectionTimeoutMS=200",
    "app.google.client-id=",
    "app.google.client-secret="
})
public @interface LocalDatabaseTest {}
