
package com.prodetect.backend.graph;

import com.prodetect.backend.auth.InstitutionAccess;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/graph")
public class GraphController {

    private final Neo4jClient neo4jClient;

    public GraphController(Neo4jClient neo4jClient) {
        this.neo4jClient = neo4jClient;
    }

    @GetMapping("/{institutionId}/{entityType}/{entityId}")
    public Map<String, Object> investigateEntity(
            @PathVariable String institutionId,
            @PathVariable String entityType,
            @PathVariable String entityId,
            @RequestParam(defaultValue = "2") int depth) {
        InstitutionAccess.requireInstitution(institutionId);
        return retrieveGraph(institutionId, entityType, entityId, depth);
    }

    @GetMapping("/expand/{institutionId}/{entityType}/{entityId}")
    public Map<String, Object> expandEntity(
            @PathVariable String institutionId,
            @PathVariable String entityType,
            @PathVariable String entityId,
            @RequestParam(defaultValue = "1") int depth) {
        InstitutionAccess.requireInstitution(institutionId);
        return retrieveGraph(institutionId, entityType, entityId, depth);
    }

    private Map<String, Object> retrieveGraph(
            String institutionId,
            String entityType,
            String entityId,
            int depth) {

        if (depth < 1 || depth > 5) {
            throw new IllegalArgumentException(
                    "Depth must be between 1 and 5."
            );
        }

        String cypher = """
                MATCH (root:Entity {
                    institutionId: $institutionId,
                    entityType: $entityType,
                    entityId: $entityId
                })

                CALL (root) {
                    OPTIONAL MATCH path =
                        (root)-[:RELATED_TO*1..5]-(connected:Entity)
                    WHERE length(path) <= $depth

                    WITH root, collect(DISTINCT path) AS paths

                    UNWIND CASE
                        WHEN size(paths) = 0 THEN [null]
                        ELSE paths
                    END AS p

                    WITH root, paths, p,
                         CASE WHEN p IS NULL THEN [] ELSE nodes(p) END AS pathNodes,
                         CASE WHEN p IS NULL THEN [] ELSE relationships(p) END AS pathRels

                    WITH root, paths,
                         collect(DISTINCT pathNodes) AS allNodeLists,
                         collect(DISTINCT pathRels) AS allRelLists

                    WITH root,
                         [node IN reduce(acc = [], nodes IN allNodeLists |
                             acc + nodes) WHERE node <> root] AS allNodes,
                         reduce(acc = [], rels IN allRelLists |
                             acc + rels) AS allRels

                    RETURN
                        [node IN allNodes | properties(node)] AS connectedNodes,
                        [rel IN allRels | {
                            source: startNode(rel).entityId,
                            sourceType: startNode(rel).entityType,
                            target: endNode(rel).entityId,
                            targetType: endNode(rel).entityType,
                            relationshipType: rel.relationshipType
                        }] AS edges
                }

                RETURN
                    properties(root) AS root,
                    connectedNodes,
                    edges
                """;

        return neo4jClient.query(cypher)
                .bind(institutionId).to("institutionId")
                .bind(entityType).to("entityType")
                .bind(entityId).to("entityId")
                .bind(depth).to("depth")
                .fetch()
                .one()
                .orElseThrow(() ->
                        new IllegalArgumentException("Entity not found."));
    }
}
