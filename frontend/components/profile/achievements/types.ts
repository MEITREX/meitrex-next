export type Achievement = {
  id: string | null | undefined; // UUID (nullable)
  name: string;
  imageUrl: string;
  description: string;
  courseId: string;
  userId: string | null | undefined; // UUID (nullable)
  completed: boolean;
  requiredCount: number | null | undefined;
  completedCount: number | null | undefined;
  trackingStartTime: string | null | undefined; // ISO-8601 Timestamp as string
  trackingEndTime: string | null | undefined; // same
};
