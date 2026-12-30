export type Me = { id: string; email: string; fullName: string; mobile: string | null; role: string; termsAcceptedAt: string | null }
export type Memorial = {
  id: string; templateId: string; fullName: string; bornOn: string | null; diedOn: string | null
  accent: string | null; font: string | null; layout: string | null; state: string; preservation: string
  visibility: string; tributesEnabled: boolean; tributesModerated: boolean; packageId: string | null
  slug: string | null; accessEndsAt: string | null; archiveEndsAt: string | null; visits: number
}
export type Detail = { memorial: Memorial; owner: boolean; sections: Record<string, string>; collaborators: string[] }
export type Template = { id: string; name: string; category: string; layout: string; accent: string; font: string; tier: number }
export type Package = {
  id: string; code: string; name: string; description: string; priceKes: number; templateTier: number; maxPhotos: number; maxVideos: number
  storageMb: number; accessDays: number; archiveDays: number; kind: string; active: boolean
}
export type Payment = {
  id: string; memorialId: string; amountKes: number; listPriceKes: number; creditKes: number
  status: string; receipt: string | null; createdAt: string
}
export type Media = {
  id: string; kind: string; caption: string; description: string; album: string; position: number; cover: boolean
  transcodeStatus: string
}
