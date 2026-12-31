package io.paramix.jpqllab.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Uygulamanın tamamı: açılışta örnek veri yüklenir, playground ve rapor uç noktaları çalışır. */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureTestDatabase // her zaman kendi gömülü H2'si: JPA testlerinin veritabanına dokunmaz
@DisplayName("Web · playground ve raporlar")
class PlaygroundControllerTest {

    @Autowired
    MockMvc mvc;

    @Test
    @DisplayName("Playground JPQL'i çalıştırır, sonucu ve üretilen SQL'i döner")
    void runsQueryAndShowsSql() throws Exception {
        mvc.perform(post("/api/jpql").contentType(MediaType.APPLICATION_JSON).content("""
                        {"query": "select e.firstName, e.salary from Employee e where e.salary > :min order by e.salary desc",
                         "params": {"min": 100000}}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rowCount").value(2))
                .andExpect(jsonPath("$.rows[0][0]").value("Ayşe"))
                .andExpect(jsonPath("$.sql[0]").value(containsString("from employees")));
    }

    @Test
    @DisplayName("Playground yazma sorgularını reddeder")
    void rejectsWrites() throws Exception {
        mvc.perform(post("/api/jpql").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\": \"delete from Employee e\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Hatalı JPQL anlaşılır bir 400 döner")
    void explainsBadQuery() throws Exception {
        mvc.perform(post("/api/jpql").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\": \"select e.salry from Employee e\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("salry")));
    }

    @Test
    @DisplayName("Hazır örneklerin hepsi hatasız çalışır")
    void examplesAllRun() throws Exception {
        String body = mvc.perform(get("/api/jpql/examples")).andReturn().getResponse().getContentAsString();
        for (String q : new com.fasterxml.jackson.databind.ObjectMapper().readValue(body, String[].class)) {
            mvc.perform(post("/api/jpql").contentType(MediaType.APPLICATION_JSON)
                            .content(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(java.util.Map.of("query", q))))
                    .andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("Rapor ve arama uç noktaları")
    void reportsAndSearch() throws Exception {
        mvc.perform(get("/api/reports/departments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(4)))
                .andExpect(jsonPath("$[0].department").value("Bilgi Teknolojileri"));

        mvc.perform(get("/api/reports/org-chart").param("managerEmail", "ayse.yilmaz@corp.io"))
                .andExpect(jsonPath("$[*].name", contains("Ayşe", "Mehmet", "Zeynep", "Can")));

        mvc.perform(get("/api/employees/search").param("dept", "IT").param("skill", "java").param("sort", "salary,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Ayşe Yılmaz"))
                .andExpect(jsonPath("$.page.totalElements").value(4));
    }
}
