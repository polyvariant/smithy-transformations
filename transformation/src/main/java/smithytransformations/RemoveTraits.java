/*
 * Copyright 2026 Polyvariant
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package smithytransformations;

import software.amazon.smithy.build.ProjectionTransformer;
import software.amazon.smithy.build.TransformContext;
import software.amazon.smithy.model.Model;
import software.amazon.smithy.model.node.Node;
import software.amazon.smithy.model.node.StringNode;
import software.amazon.smithy.model.selector.Selector;
import software.amazon.smithy.model.shapes.Shape;
import software.amazon.smithy.model.shapes.ShapeId;
import software.amazon.smithy.model.traits.Trait;
import software.amazon.smithy.model.transform.ModelTransformer;

import java.util.HashSet;
import java.util.Set;

/**
 * Strips traits off shapes, either model-wide or per shape.
 *
 * <p>Per shape: a shape carrying {@code @removeTraits([...])} loses the listed traits. Only that
 * shape is touched — not its members, not other shapes with the same traits — so it's meant to be
 * {@code apply}-ed to a specific shape (or member) you don't own.
 *
 * <p>Model-wide: configured by the {@code smithytransformations#removeTraits} metadata key, whose shape (and therefore whose
 * validation) is declared with {@code @metadata} in {@code smithytransformations.smithy}. Metadata
 * rather than a trait, because the transformation is model-wide and has no shape to attach itself
 * to.
 *
 * <p>Each entry is a {@link Selector} matching the <em>trait definition shapes</em> to strip, so the
 * full selector grammar is available: {@code [trait|trait][id|namespace = 'smithy.rules']} for a
 * whole namespace, {@code [id = 'smithy.api#deprecated']} for a single trait.
 */
public final class RemoveTraits implements ProjectionTransformer {

    /** Metadata key holding the selectors. Kept in sync with the {@code @metadata} declaration. */
    static final String METADATA_KEY = "smithytransformations#removeTraits";

    @Override
    public String getName() {
        return "removeTraits";
    }

    @Override
    public Model transform(TransformContext context) {
        Model model = context.getModel();

        // Resolve the selectors up front: every match is a trait definition shape whose
        // id we then strip wherever it is applied.
        Set<ShapeId> globalIds = new HashSet<>();
        Node selectorsNode = model.getMetadataProperty(METADATA_KEY).orElse(null);
        if (selectorsNode != null) {
            for (String selector : selectorsNode.expectArrayNode().getElementsAs(StringNode::getValue)) {
                for (Shape match : Selector.parse(selector).select(model)) {
                    globalIds.add(match.getId());
                }
            }
        }

        boolean anyLocal = model.getShapesWithTrait(RemoveTraitsTrait.class)
            .stream()
            .anyMatch(shape -> !shape.expectTrait(RemoveTraitsTrait.class).getValues().isEmpty());

        if (globalIds.isEmpty() && !anyLocal) {
            return model;
        }

        // The predicate sees each shape as it was in the input model, so a shape's own
        // @removeTraits is still visible even if a global selector strips that trait too.
        return ModelTransformer.create().removeTraitsIf(
            model,
            (Shape shape, Trait trait) -> {
                ShapeId id = trait.toShapeId();
                return globalIds.contains(id)
                    || shape.getTrait(RemoveTraitsTrait.class)
                        .map(local -> local.getValues().contains(id))
                        .orElse(false);
            });
    }
}
