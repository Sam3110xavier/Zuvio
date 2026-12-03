import ComposeApp
import GoogleSignIn
import UIKit

final class GoogleDriveAuthorizationHost: NSObject, GoogleDriveAuthorization {
    private static let scope = "https://www.googleapis.com/auth/drive.appdata"

    func requestToken(interactive: Bool, completion: DriveTokenCallback) {
        Task { @MainActor in
            guard let clientID = Bundle.main.object(forInfoDictionaryKey: "GIDClientID") as? String,
                  !clientID.isEmpty, !clientID.hasPrefix("unconfigured.") else {
                completion.complete(token: nil, retryable: false)
                return
            }

            do {
                let signIn = GIDSignIn.sharedInstance
                let user: GIDGoogleUser
                if interactive {
                    guard var presenter = UIApplication.shared.connectedScenes
                        .compactMap({ $0 as? UIWindowScene })
                        .filter({ $0.activationState == .foregroundActive })
                        .compactMap({ $0.windows.first(where: { $0.isKeyWindow })?.rootViewController })
                        .first else {
                        completion.complete(token: nil, retryable: false)
                        return
                    }
                    while let next = presenter.presentedViewController { presenter = next }
                    let result = try await signIn.signIn(withPresenting: presenter, hint: nil,
                                                         additionalScopes: [Self.scope])
                    user = result.user
                } else if let current = signIn.currentUser {
                    user = current
                } else {
                    user = try await signIn.restorePreviousSignIn()
                }

                guard user.grantedScopes?.contains(Self.scope) == true else {
                    completion.complete(token: nil, retryable: false)
                    return
                }
                let refreshed = try await user.refreshTokensIfNeeded()
                completion.complete(token: refreshed.accessToken.tokenString, retryable: false)
            } catch {
                let cause = error as NSError
                let underlying = cause.userInfo[NSUnderlyingErrorKey] as? NSError
                let retryable = cause.domain == NSURLErrorDomain || underlying?.domain == NSURLErrorDomain
                completion.complete(token: nil, retryable: retryable)
            }
        }
    }
}
