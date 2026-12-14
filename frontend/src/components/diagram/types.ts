/**
 * SVG 论证图示数据模型（与 B 域嵌套/集合关系契约对齐）
 * 正式布局与交互引擎将在 M2（UC-10）落地。
 */

export type RelationType = 'S' | 'A' | 'J' | 'M' | 'I';

export type EndpointKind = 'PROPOSITION' | 'RELATION';

export interface RelationEndpointRef {
  kind: EndpointKind;
  id: string;
}

export interface DiagramPropositionNode {
  id: string;
  code: string;
  labelCode: string;
  text: string;
  segmentId: string;
  nonArgumentative?: boolean;
}

export interface DiagramRelationItem {
  id: string;
  code: string;
  type: RelationType;
  fromRef?: RelationEndpointRef;
  toRef?: RelationEndpointRef;
  memberRefs?: RelationEndpointRef[];
}
