// Work-order unit area is stored to eight decimal places. Convert it to
// integer units before multiplying so binary floating-point does not turn an
// exact four-place result into a smaller one during truncation.
export function scrapAreaFourPlaceUnits(singlePcsArea: number, quantity: number): number {
  const unitAreaAtEightPlaces = Math.round(singlePcsArea * 100_000_000)
  return unitAreaAtEightPlaces * quantity / 10_000
}

export function truncatedScrapArea(singlePcsArea: number, quantity: number): number {
  return Math.trunc(scrapAreaFourPlaceUnits(singlePcsArea, quantity)) / 10_000
}
