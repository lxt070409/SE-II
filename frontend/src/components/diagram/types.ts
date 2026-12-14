/**
 * SVG 论证图示数据模型：直接复用 OpenAPI 自动生成的强类型，避免手写漂移。
 */

export type {
  AnnotationProposition,
  AnnotationRef,
  AnnotationRelation,
  DirectedAnnotationRelation,
  IdentityAnnotationRelation,
} from '@/api/generated';

export {
  AnnotationRef as AnnotationRefNamespace,
  DirectedAnnotationRelation as DirectedRelationNamespace,
  IdentityAnnotationRelation as IdentityRelationNamespace,
} from '@/api/generated';
