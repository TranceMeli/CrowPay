# CrowPay interface review

[Open the interactive mockups](crowpay-experience.html) in a browser. All four screens share local sample data. The prototype uses no backend or persistent storage and resets on reload.

## Mockups

| Screen | Design proposal |
| --- | --- |
| Wallet | Give the personal balance the strongest visual emphasis. Group merchant credit in tinted, named rows. Present the open payment request beside the wallet rather than among completed activity. |
| Get a voucher | Put the destination and four amount cards in one form. Show the selected credit and destination alongside it. Give the issued code its own panel with Copy and a clear route to redemption. |
| Payment review | Show the merchant, the split between matching merchant credit and personal funds, the final total, and the remaining personal balance. Put the amount on the confirmation button. |
| Merchant payouts | Separate account details, verification, and payout into successive steps. Keep the fictional reference card alongside the active form and show company balance separately from turnover. |

## Recommended changes in implementation order

1. **Unify shared components.** Use the same labels, error treatment, and button sizing in custom React views and Ant Design screens. Centralize CrowPay's forest and mint theme so the merchant area matches the wallet. Use a spacing scale of 4, 8, 12, 16, 24, 32, and 48 px, with 8 px control radii and 16 px card radii. Use the existing system font with tabular figures for amounts.
2. **Make money movement explicit.** Separate spendable balances by destination. Before confirmation, show the payee, sources, total, and balance impact. After confirmation, display the backend receipt and reference. Monetary success states should use the result returned by the API.
3. **Put recovery beside the field.** The merchant form should identify which card detail failed and retain entered values. A rejected or expired verification code should offer a new code. Place payment and voucher failures near the action and give them a clear retry path.
4. **Design the other states before rollout.** Add a meaningful empty message to payment requests and activity. Use loading placeholders for balances and lists, show unavailable balances with a retry action, and preserve the payment ID while retrying an ambiguous response. On small screens, stack the summary above the primary confirmation action where reviewing it is essential.
5. **Verify accessibility and performance.** Check keyboard-only flows, visible focus, screen-reader announcements for errors and receipts, reduced-motion behavior, narrow-screen layouts, and text contrast. Keep mobile targets at least 44 px tall in the main flows. Measure load time before adding fonts, charts, or motion libraries.

## Design decisions

The prototype uses forest green for primary actions, mint for the selected state, muted surfaces for merchant credit, and explicit text for every status. Interactions use a 160 ms transition with reduced motion support. Layouts stack on smaller screens and the prototype includes a functional inline error, loading feedback, and confirmation states. Data and wording are illustrative. The application continues using React, Ant Design, and the existing icon libraries.

The [Crow icon](https://fontawesome.com/icons/crow?f=classic&s=solid) by Fonticons, Inc. is part of Font Awesome Free and licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
