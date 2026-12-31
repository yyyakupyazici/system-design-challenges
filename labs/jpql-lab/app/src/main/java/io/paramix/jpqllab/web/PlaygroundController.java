package io.paramix.jpqllab.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ProblemDetail;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/jpql")
public class PlaygroundController {

    private final PlaygroundService playground;

    public PlaygroundController(PlaygroundService playground) {
        this.playground = playground;
    }

    @PostMapping
    public PlaygroundService.PlaygroundResult run(@Valid @RequestBody PlaygroundRequest request) {
        return playground.run(request.query(), request.params(), request.maxResults());
    }

    /** Denemek için hazır sorgular. */
    @GetMapping("/examples")
    public List<String> examples() {
        return List.of(
                "select e.firstName, e.salary from Employee e where e.salary > 90000 order by e.salary desc",
                "select d.name, count(e) from Department d left join d.employees e group by d.name",
                "select e from Employee e join fetch e.department where e.department.code = 'IT'",
                "select e.firstName from Employee e where 'java' member of e.skills",
                "select c.firstName, c.agency from Contractor c",
                "select e.firstName, type(e) from Employee e where type(e) = Contractor",
                "select e.firstName, dense_rank() over (order by e.salary desc) from Employee e where e.salary is not null",
                "select e.firstName from Employee e where not exists (select 1 from Assignment a where a.employee = e)");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail badQuery(IllegalArgumentException ex) {
        // Hibernate'in sözdizimi/semantik hataları da IllegalArgumentException olarak gelir
        Throwable root = ex;
        while (root.getCause() != null) root = root.getCause();
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, root.getMessage());
    }

    public record PlaygroundRequest(@NotBlank String query, Map<String, Object> params, Integer maxResults) {
    }
}
