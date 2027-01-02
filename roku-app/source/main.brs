sub Main(args as Dynamic)
    screen = CreateObject("roSGScreen")
    port = CreateObject("roMessagePort")
    screen.SetMessagePort(port)

    if args = invalid then args = {}
    sceneName = "PlayerScene"
    if args.DoesExist("browser") and args.browser = "1" then sceneName = "BrowserScene"

    scene = screen.CreateScene(sceneName)
    scene.launchArgs = args

    input = CreateObject("roInput")
    input.SetMessagePort(port)
    screen.Show()

    while true
        msg = wait(0, port)
        if type(msg) = "roSGScreenEvent"
            if msg.IsScreenClosed() then return
        else if type(msg) = "roInputEvent"
            if msg.IsInput()
                inputArgs = msg.GetInfo()
                if inputArgs <> invalid then scene.launchArgs = inputArgs
            end if
        end if
    end while
end sub
